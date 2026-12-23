package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.VideoInput;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.net.ssl.SSLSocket;

/** Reusable client for the independent native media connection. */
public final class MultimediaClientLink implements AutoCloseable {
    public record Output(UUID channel, UUID source, Category category, float gain, Coordinates position, Frame frame) { }
    public record Coordinates(double x, double y, double z) { }
    public enum LinkState { CONNECTING, CONNECTED, UNREACHABLE, TLS_FAILED, REJECTED, DISCONNECTED }
    public record Diagnostics(LinkState state, long receivedBytes, long sentBytes,
                              Format receivedFormat, Format sentFormat, boolean backlogged) { }
    private record Grant(Access access, long generation, long[] videoGenerations, Format preferred) {
        long videoGeneration(VideoInput input) { return videoGenerations[input.ordinal()]; }
    }
    private record RawMicConsent(UUID channel) { }
    private record Publish(UUID channel, long generation, RawMicConsent consent, Frame frame, VideoInput input,
                           long queuedAt) { }
    private record Controls(boolean muted, boolean deafened) { }

    private final MultimediaControl.Endpoint offer;
    private final InetAddress host;
    private final Consumer<Output> receiver;
    private final BiConsumer<UUID, UUID> revokedVideoSource;
    private final Runnable ended;
    private final boolean h264Enabled;
    private final AtomicBoolean jpegOnly = new AtomicBoolean();
    private final ConcurrentHashMap<UUID, Grant> grants = new ConcurrentHashMap<>();
    private final LinkedBlockingDeque<Publish> outbound;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Controls controls = new Controls(false, false);
    private volatile RawMicConsent rawMicConsent;
    private volatile SSLSocket socket;
    private volatile boolean connected;
    private volatile boolean typedVideo;
    private volatile List<MultimediaData.Screen> blockScreens = List.of();
    private volatile Map<UUID, Map<String, MultimediaData.MeshView>> meshScreens = Map.of();
    private volatile long videoWriteStarted;
    private long nextGrant;
    private volatile LinkState linkState = LinkState.CONNECTING;
    private volatile long receivedBytes;
    private volatile long sentBytes;
    private volatile long videoSentFrames;
    private volatile Format receivedFormat;
    private volatile Format sentFormat;

    public MultimediaClientLink(MultimediaControl.Endpoint offer, InetAddress host, Consumer<Output> receiver, Runnable ended) {
        this(offer, host, receiver, ended, null);
    }

    public MultimediaClientLink(MultimediaControl.Endpoint offer, InetAddress host, Consumer<Output> receiver,
                                Runnable ended, BiConsumer<UUID, UUID> revokedVideoSource) {
        this(offer, host, receiver, ended, revokedVideoSource, false);
    }

    public MultimediaClientLink(MultimediaControl.Endpoint offer, InetAddress host, Consumer<Output> receiver,
                                Runnable ended, BiConsumer<UUID, UUID> revokedVideoSource, boolean h264Enabled) {
        this.h264Enabled = h264Enabled;
        this.revokedVideoSource = revokedVideoSource;
        this.offer = offer;
        this.host = host;
        this.receiver = receiver;
        this.ended = ended;
        outbound = new LinkedBlockingDeque<>(offer.medium() == Format.PCM_16K_MONO.medium() ? 6 : 4);
    }

    public boolean connected() { return connected && !closed.get(); }

    /** Counts application media payload bytes. Control messages and transport overhead are excluded. */
    public Diagnostics diagnostics() {
        return new Diagnostics(linkState, receivedBytes, sentBytes, receivedFormat, sentFormat,
                connected() && videoBacklogged(System.nanoTime()));
    }

    /** Counts video frames written to the relay after all grants and format checks. */
    public long videoSentFrames() { return videoSentFrames; }
    public List<MultimediaData.Screen> blockScreens() { return blockScreens; }
    public MultimediaData.MeshView meshScreen(UUID instance, String node) {
        var nodes = meshScreens.get(instance);
        return nodes == null ? null : nodes.get(node);
    }

    public Access access(UUID channel) {
        var grant = grants.get(channel);
        return grant == null ? Access.NONE : grant.access();
    }

    public long grantGeneration(UUID channel) {
        var grant = grants.get(channel);
        return grant == null ? 0 : grant.generation();
    }

    public boolean canReceive(UUID channel, long generation) {
        var grant = grants.get(channel);
        return connected() && grant != null && grant.generation() == generation && grant.access().receive();
    }

    public boolean canPublish(UUID channel, long generation) {
        var grant = grants.get(channel);
        return connected() && grant != null && grant.generation() == generation && grant.access().publish();
    }
    public long videoGrantGeneration(UUID channel, VideoInput input) {
        var grant = grants.get(channel);
        return grant == null ? 0 : grant.videoGeneration(input);
    }

    public boolean canPublishVideo(UUID channel, long generation, VideoInput input) {
        return connected() && generation != 0 && generation == videoGrantGeneration(channel, input);
    }

    public java.util.Set<UUID> channels() { return java.util.Set.copyOf(grants.keySet()); }

    public void start() {
        if (started.compareAndSet(false, true)) Thread.startVirtualThread(this::read);
    }

    public boolean publish(UUID channel, Frame frame, boolean shareWithPlugin) {
        return publish(channel, grantGeneration(channel), frame, shareWithPlugin);
    }

    public boolean publish(UUID channel, long generation, Frame frame, boolean shareWithPlugin) {
        if (frame.format().medium() != offer.medium() || frame.format() == Format.H264_IDR
                || frame.format() == Format.PCM_48K_MONO && preferredAudioFormat(channel) != Format.PCM_48K_MONO
                || !canPublish(channel, generation)) return false;
        var consent = rawMicConsent;
        return enqueue(new Publish(channel, generation,
                shareWithPlugin && consent != null && consent.channel().equals(channel) ? consent : null, frame, null, 0));
    }

    public Format preferredAudioFormat(UUID channel) {
        var grant = grants.get(channel);
        return grant != null && grant.preferred() == Format.PCM_48K_MONO ? Format.PCM_48K_MONO : Format.PCM_16K_MONO;
    }

    public Format preferredVideoFormat(UUID channel) {
        var grant = grants.get(channel);
        return grant == null || jpegOnly.get() ? Format.JPEG : grant.preferred();
    }

    public void useJpegOnly() {
        if (h264Enabled) jpegOnly.set(true);
    }

    public boolean publishVideo(UUID channel, long generation, Frame frame, VideoInput input) {
        return offer.medium() == Format.JPEG.medium() && (frame.format() == Format.JPEG
                || frame.format() == Format.H264_IDR && preferredVideoFormat(channel) == Format.H264_IDR)
                && canPublishVideo(channel, generation, input)
                && enqueue(new Publish(channel, generation, null, frame, input, System.nanoTime()));
    }

    public boolean videoBacklogged(long now) {
        if (offer.medium() != Format.JPEG.medium()) return false;
        long writing = videoWriteStarted;
        if (writing != 0 && now - writing >= TimeUnit.MILLISECONDS.toNanos(200)) return true;
        if (outbound.remainingCapacity() != 0) return false;
        var waiting = outbound.peekFirst();
        // A burst of fresh IDRs can fill the queue even while the writer is keeping up on average.
        return waiting != null && now - waiting.queuedAt() >= TimeUnit.MILLISECONDS.toNanos(50);
    }

    private boolean enqueue(Publish publication) {
        if (outbound.offerLast(publication)) return true;
        outbound.pollFirst();
        return outbound.offerLast(publication);
    }

    public void controls(boolean muted, boolean deafened) { controls = new Controls(muted, deafened); }
    public void clearOutgoing() { outbound.clear(); }

    public synchronized void shareMicrophone(UUID channel) {
        rawMicConsent = channel != null && connected() && offer.medium() == Format.PCM_16K_MONO.medium() && access(channel).publish()
                ? new RawMicConsent(channel) : null;
    }

    public boolean sharesMicrophone(UUID channel) {
        var current = rawMicConsent;
        return current != null && current.channel().equals(channel);
    }

    private synchronized void applyGrant(UUID channel, Access access, int videoInputs, Format format) throws IOException {
        if (!access.publish() && sharesMicrophone(channel)) rawMicConsent = null;
        if (access.equals(Access.NONE)) grants.remove(channel);
        else {
            if (grants.size() >= 128 && !grants.containsKey(channel)) throw new IOException("Media grant limit");
            var previous = grants.get(channel);
            long generation = previous != null && previous.access().equals(access) ? previous.generation() : ++nextGrant;
            var inputs = VideoInput.values();
            var videoGenerations = new long[inputs.length];
            for (var input : inputs) {
                if ((videoInputs & 1 << input.ordinal()) == 0) continue;
                long prior = previous == null ? 0 : previous.videoGeneration(input);
                videoGenerations[input.ordinal()] = prior != 0 ? prior : ++nextGrant;
            }
            grants.put(channel, new Grant(access, generation, videoGenerations, format));
        }
    }

    private void read() {
        boolean tlsEstablished = false;
        try {
            var context = MultimediaTls.pinnedClient(offer.fingerprint());
            try (var connection = (SSLSocket) context.getSocketFactory().createSocket()) {
                socket = connection;
                if (closed.get()) return;
                connection.setEnabledProtocols(new String[] { "TLSv1.3" });
                if (offer.medium() == Format.JPEG.medium() && revokedVideoSource != null) {
                    var parameters = connection.getSSLParameters();
                    var protocols = new java.util.ArrayList<String>();
                    if (h264Enabled) protocols.add(MultimediaData.H264_PROTOCOL);
                    protocols.addAll(List.of(MultimediaData.MESH_SCREEN_PROTOCOL, MultimediaData.BLOCK_SCREEN_PROTOCOL,
                            MultimediaData.VIDEO_INPUT_PROTOCOL, MultimediaData.VIDEO_REVOKE_PROTOCOL));
                    parameters.setApplicationProtocols(protocols.toArray(String[]::new));
                    connection.setSSLParameters(parameters);
                } else if (offer.medium() == Format.PCM_16K_MONO.medium()) {
                    var parameters = connection.getSSLParameters();
                    parameters.setApplicationProtocols(new String[] { MultimediaData.PCM48_PROTOCOL });
                    connection.setSSLParameters(parameters);
                }
                connection.setTcpNoDelay(true);
                // Keep old video frames from accumulating behind a slow receiver.
                if (offer.medium() == Format.JPEG.medium()) connection.setSendBufferSize(32 * 1024);
                connection.connect(new InetSocketAddress(host, offer.port()), 4_000);
                connection.setSoTimeout(5_000);
                connection.startHandshake();
                tlsEstablished = true;
                String protocol = connection.getApplicationProtocol();
                boolean supportsBlockScreens = MultimediaData.supportsBlockScreens(protocol);
                boolean supportsMeshScreens = MultimediaData.supportsMeshScreens(protocol);
                boolean h264 = MultimediaData.H264_PROTOCOL.equals(protocol);
                boolean pcm48 = MultimediaData.PCM48_PROTOCOL.equals(protocol);
                typedVideo = supportsBlockScreens || MultimediaData.VIDEO_INPUT_PROTOCOL.equals(protocol);
                boolean scopedVideoRevocation = typedVideo || MultimediaData.VIDEO_REVOKE_PROTOCOL.equals(protocol);
                var out = new DataOutputStream(new BufferedOutputStream(connection.getOutputStream()));
                var in = new DataInputStream(new BufferedInputStream(connection.getInputStream()));
                out.writeInt(MultimediaData.MAGIC);
                out.write(offer.ticket());
                out.flush();
                if (in.readInt() != MultimediaData.MAGIC) throw new IOException("Unexpected multimedia handshake");
                connection.setSoTimeout(0);
                connected = true;
                linkState = LinkState.CONNECTED;
                Thread.startVirtualThread(() -> write(out, h264));
                while (connected()) {
                    switch (in.readUnsignedByte()) {
                        case MultimediaData.GRANT -> {
                            UUID channel = MultimediaData.readId(in);
                            var access = new Access(in.readBoolean(), in.readBoolean());
                            var format = MultimediaData.readFormat(in, offer.medium());
                            if (format == Format.H264_IDR && !h264 || format == Format.PCM_48K_MONO && !pcm48)
                                throw new IOException("Unnegotiated multimedia format");
                            int inputs = typedVideo ? in.readUnsignedByte()
                                    : offer.medium() == Format.JPEG.medium() && access.publish() ? MultimediaData.ALL_VIDEO_INPUTS : 0;
                            if ((inputs & ~MultimediaData.ALL_VIDEO_INPUTS) != 0 || typedVideo && (inputs != 0) != access.publish())
                                throw new IOException("Invalid video input grant");
                            applyGrant(channel, access, inputs, format);
                        }
                        case MultimediaData.OUTPUT -> {
                            var output = readOutput(in);
                            if (output.frame().format() == Format.H264_IDR && (!h264 || jpegOnly.get())) continue;
                            if (output.frame().format() == Format.PCM_48K_MONO && !pcm48)
                                throw new IOException("Unnegotiated 48 kHz voice frame");
                            if (access(output.channel()).receive() && !closed.get()) {
                                receivedFormat = output.frame().format();
                                receivedBytes += output.frame().size();
                                receiver.accept(output);
                            }
                        }
                        case MultimediaData.REVOKE_VIDEO_SOURCE -> {
                            if (!scopedVideoRevocation) throw new IOException("Unexpected video revocation");
                            revokedVideoSource.accept(MultimediaData.readId(in), MultimediaData.readId(in));
                        }
                        case MultimediaData.BLOCK_SCREENS -> {
                            if (!supportsBlockScreens) throw new IOException("Unexpected block screens");
                            blockScreens = MultimediaData.readScreens(in);
                        }
                        case MultimediaData.MESH_SCREENS -> {
                            if (!supportsMeshScreens) throw new IOException("Unexpected mesh screens");
                            var indexed = new HashMap<UUID, Map<String, MultimediaData.MeshView>>();
                            for (var screen : MultimediaData.readMeshScreens(in)) {
                                var target = screen.target();
                                indexed.computeIfAbsent(target.instance(), ignored -> new HashMap<>())
                                        .putIfAbsent(target.node(), screen);
                            }
                            meshScreens = indexed;
                        }
                        default -> throw new IOException("Unexpected server media message");
                    }
                }
            }
        } catch (javax.net.ssl.SSLException | java.security.GeneralSecurityException failed) {
            if (!closed.get()) linkState = connected ? LinkState.DISCONNECTED : LinkState.TLS_FAILED;
        } catch (IOException failed) {
            if (!closed.get()) linkState = connected ? LinkState.DISCONNECTED
                    : tlsEstablished ? LinkState.REJECTED : LinkState.UNREACHABLE;
        } finally {
            close();
            grants.clear();
            blockScreens = List.of();
            meshScreens = Map.of();
            ended.run();
        }
    }

    private Output readOutput(DataInputStream in) throws IOException {
        UUID channel = MultimediaData.readId(in);
        UUID source = MultimediaData.readId(in);
        var category = MultimediaData.readCategory(in);
        float gain = in.readFloat();
        if (!Float.isFinite(gain) || gain < 0 || gain > 2) throw new IOException("Invalid media gain");
        Coordinates position = null;
        if (in.readBoolean()) {
            position = new Coordinates(in.readDouble(), in.readDouble(), in.readDouble());
            if (!Double.isFinite(position.x()) || !Double.isFinite(position.y()) || !Double.isFinite(position.z()))
                throw new IOException("Invalid media position");
        }
        return new Output(channel, source, category, gain, position, MultimediaData.readFrame(in, offer.medium()));
    }

    private void write(DataOutputStream out, boolean h264) {
        Controls sent = null;
        boolean fallbackSent = false;
        try {
            while (connected()) {
                var publish = outbound.pollFirst(250, TimeUnit.MILLISECONDS);
                if (closed.get()) return;
                if (h264 && jpegOnly.get() && !fallbackSent) {
                    out.writeByte(MultimediaData.VIDEO_JPEG_ONLY);
                    out.flush();
                    fallbackSent = true;
                }
                var current = controls;
                if (offer.medium() == Format.PCM_16K_MONO.medium() && !current.equals(sent)) {
                    out.writeByte(MultimediaData.CONTROLS);
                    out.writeBoolean(current.muted());
                    out.writeBoolean(current.deafened());
                    sent = current;
                }
                if (publish != null && (publish.frame().format() != Format.H264_IDR
                        || preferredVideoFormat(publish.channel()) == Format.H264_IDR) && (publish.input() == null ? canPublish(publish.channel(), publish.generation())
                        : canPublishVideo(publish.channel(), publish.generation(), publish.input()))) {
                    if (offer.medium() == Format.JPEG.medium()) videoWriteStarted = System.nanoTime();
                    out.writeByte(MultimediaData.PUBLISH);
                    MultimediaData.writeId(out, publish.channel());
                    out.writeBoolean(publish.consent() != null && publish.consent() == rawMicConsent);
                    if (typedVideo) out.writeByte(publish.input() == null ? 0 : publish.input().ordinal() + 1);
                    MultimediaData.writeFrame(out, publish.frame());
                    out.flush();
                    sentFormat = publish.frame().format();
                    sentBytes += publish.frame().size();
                    if (offer.medium() == Format.JPEG.medium()) videoSentFrames++;
                } else {
                    out.writeByte(MultimediaData.KEEPALIVE);
                    out.flush();
                }
                videoWriteStarted = 0;
            }
        } catch (IOException failed) {
            if (!closed.get()) linkState = LinkState.DISCONNECTED;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            videoWriteStarted = 0;
            close();
        }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (linkState == LinkState.CONNECTED || linkState == LinkState.CONNECTING) linkState = LinkState.DISCONNECTED;
        outbound.clear();
        var connection = socket;
        if (connection != null) {
            try { connection.close(); }
            catch (IOException ignored) { }
        }
    }
}
