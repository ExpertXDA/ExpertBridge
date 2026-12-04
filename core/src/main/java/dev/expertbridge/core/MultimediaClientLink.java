package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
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
    private record Grant(Access access, long generation) { }
    private record RawMicConsent(UUID channel) { }
    private record Publish(UUID channel, long generation, RawMicConsent consent, Frame frame) { }
    private record Controls(boolean muted, boolean deafened) { }

    private final MultimediaControl.Endpoint offer;
    private final InetAddress host;
    private final Consumer<Output> receiver;
    private final BiConsumer<UUID, UUID> revokedVideoSource;
    private final Runnable ended;
    private final ConcurrentHashMap<UUID, Grant> grants = new ConcurrentHashMap<>();
    private final LinkedBlockingDeque<Publish> outbound;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Controls controls = new Controls(false, false);
    private volatile RawMicConsent rawMicConsent;
    private volatile SSLSocket socket;
    private volatile boolean connected;
    private long nextGrant;

    public MultimediaClientLink(MultimediaControl.Endpoint offer, InetAddress host, Consumer<Output> receiver, Runnable ended) {
        this(offer, host, receiver, ended, null);
    }

    public MultimediaClientLink(MultimediaControl.Endpoint offer, InetAddress host, Consumer<Output> receiver,
                                Runnable ended, BiConsumer<UUID, UUID> revokedVideoSource) {
        this.revokedVideoSource = revokedVideoSource;
        this.offer = offer;
        this.host = host;
        this.receiver = receiver;
        this.ended = ended;
        outbound = new LinkedBlockingDeque<>(offer.medium() == Format.PCM_16K_MONO.medium() ? 6 : 2);
    }

    public boolean connected() { return connected && !closed.get(); }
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
    public java.util.Set<UUID> channels() { return java.util.Set.copyOf(grants.keySet()); }

    public void start() {
        if (started.compareAndSet(false, true)) Thread.startVirtualThread(this::read);
    }

    public boolean publish(UUID channel, Frame frame, boolean shareWithPlugin) {
        return publish(channel, grantGeneration(channel), frame, shareWithPlugin);
    }

    public boolean publish(UUID channel, long generation, Frame frame, boolean shareWithPlugin) {
        if (frame.format().medium() != offer.medium() || !canPublish(channel, generation)) return false;
        var consent = rawMicConsent;
        var publication = new Publish(channel, generation,
                shareWithPlugin && consent != null && consent.channel().equals(channel) ? consent : null, frame);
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

    private synchronized void applyGrant(UUID channel, Access access) throws IOException {
        if (!access.publish() && sharesMicrophone(channel)) rawMicConsent = null;
        if (access.equals(Access.NONE)) grants.remove(channel);
        else {
            if (grants.size() >= 128 && !grants.containsKey(channel)) throw new IOException("Media grant limit");
            var previous = grants.get(channel);
            if (previous == null || !previous.access().equals(access)) grants.put(channel, new Grant(access, ++nextGrant));
        }
    }

    private void read() {
        try {
            var context = MultimediaTls.pinnedClient(offer.fingerprint());
            try (var connection = (SSLSocket) context.getSocketFactory().createSocket()) {
                socket = connection;
                if (closed.get()) return;
                connection.setEnabledProtocols(new String[] { "TLSv1.3" });
                if (offer.medium() == Format.JPEG.medium() && revokedVideoSource != null) {
                    var parameters = connection.getSSLParameters();
                    parameters.setApplicationProtocols(new String[] { MultimediaData.VIDEO_REVOKE_PROTOCOL });
                    connection.setSSLParameters(parameters);
                }
                connection.setTcpNoDelay(true);
                connection.connect(new InetSocketAddress(host, offer.port()), 4_000);
                connection.setSoTimeout(5_000);
                connection.startHandshake();
                boolean scopedVideoRevocation = MultimediaData.VIDEO_REVOKE_PROTOCOL.equals(connection.getApplicationProtocol());
                var out = new DataOutputStream(new BufferedOutputStream(connection.getOutputStream()));
                var in = new DataInputStream(new BufferedInputStream(connection.getInputStream()));
                out.writeInt(MultimediaData.MAGIC);
                out.write(offer.ticket());
                out.flush();
                if (in.readInt() != MultimediaData.MAGIC) throw new IOException("Unexpected multimedia handshake");
                connection.setSoTimeout(0);
                connected = true;
                Thread.startVirtualThread(() -> write(out));
                while (connected()) {
                    switch (in.readUnsignedByte()) {
                        case MultimediaData.GRANT -> {
                            UUID channel = MultimediaData.readId(in);
                            var access = new Access(in.readBoolean(), in.readBoolean());
                            MultimediaData.readFormat(in, offer.medium());
                            applyGrant(channel, access);
                        }
                        case MultimediaData.OUTPUT -> {
                            var output = readOutput(in);
                            if (access(output.channel()).receive() && !closed.get()) receiver.accept(output);
                        }
                        case MultimediaData.REVOKE_VIDEO_SOURCE -> {
                            if (!scopedVideoRevocation) throw new IOException("Unexpected video revocation");
                            revokedVideoSource.accept(MultimediaData.readId(in), MultimediaData.readId(in));
                        }
                        default -> throw new IOException("Unexpected server media message");
                    }
                }
            }
        } catch (IOException | java.security.GeneralSecurityException ignored) {
        } finally {
            close();
            grants.clear();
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

    private void write(DataOutputStream out) {
        Controls sent = null;
        try {
            while (connected()) {
                var publish = outbound.pollFirst(250, TimeUnit.MILLISECONDS);
                if (closed.get()) return;
                var current = controls;
                if (offer.medium() == Format.PCM_16K_MONO.medium() && !current.equals(sent)) {
                    out.writeByte(MultimediaData.CONTROLS);
                    out.writeBoolean(current.muted());
                    out.writeBoolean(current.deafened());
                    sent = current;
                }
                if (publish != null && canPublish(publish.channel(), publish.generation())) {
                    out.writeByte(MultimediaData.PUBLISH);
                    MultimediaData.writeId(out, publish.channel());
                    out.writeBoolean(publish.consent() != null && publish.consent() == rawMicConsent);
                    MultimediaData.writeFrame(out, publish.frame());
                } else {
                    out.writeByte(MultimediaData.KEEPALIVE);
                }
                out.flush();
            }
        } catch (IOException ignored) {
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            close();
        }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        outbound.clear();
        var connection = socket;
        if (connection != null) {
            try { connection.close(); }
            catch (IOException ignored) { }
        }
    }
}
