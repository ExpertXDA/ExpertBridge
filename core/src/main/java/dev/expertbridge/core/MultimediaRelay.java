package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.api.Multimedia.VideoInput;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/** One listener and one independent queue per connection in a single medium. */
public final class MultimediaRelay implements Closeable {
    private static final long TICKET_LIFETIME = Duration.ofSeconds(15).toNanos();
    private static final int CLIENT_LIMIT = 128;
    private record Permit(UUID player, long expires) { }
    private record Grant(Access access, Format format, boolean resetReceive, int videoInputs, int continuousInputs) { }
    private record VideoSource(UUID channel, UUID source) { }

    private final MultimediaRouter router;
    private final Medium medium;
    private final byte[] fingerprint;
    private final SSLServerSocket listener;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Permit> tickets = new HashMap<>();
    private final Map<UUID, Link> links = new HashMap<>();
    private final Set<SSLSocket> sockets = new HashSet<>();
    private final Semaphore handshakes = new Semaphore(16);
    private boolean closed;

    public MultimediaRelay(MultimediaRouter router, Medium medium, SSLContext context, byte[] fingerprint,
                           InetSocketAddress bind) throws IOException {
        this.router = router;
        this.medium = medium;
        this.fingerprint = fingerprint.clone();
        listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        try {
            listener.setEnabledProtocols(new String[] { "TLSv1.3" });
            if (medium == Medium.VIDEO) {
                var parameters = listener.getSSLParameters();
                parameters.setApplicationProtocols(new String[] {
                        MultimediaData.H264_PROTOCOL, MultimediaData.MESH_SCREEN_PROTOCOL, MultimediaData.BLOCK_SCREEN_PROTOCOL,
                        MultimediaData.VIDEO_INPUT_PROTOCOL, MultimediaData.VIDEO_REVOKE_PROTOCOL });
                listener.setSSLParameters(parameters);
            }
            listener.bind(bind, 32);
        } catch (IOException | RuntimeException error) {
            closeQuietly(listener);
            throw error;
        }
        Thread.startVirtualThread(this::accept);
    }

    public synchronized MultimediaControl.Endpoint offer(UUID player, long epoch, int publicPort) {
        long now = System.nanoTime();
        tickets.entrySet().removeIf(entry -> now - entry.getValue().expires() >= 0);
        if (closed || links.size() >= CLIENT_LIMIT || links.containsKey(player) || tickets.size() >= CLIENT_LIMIT
                || tickets.values().stream().anyMatch(permit -> permit.player().equals(player))) return null;
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        tickets.put(token(bytes), new Permit(player, now + TICKET_LIFETIME));
        return new MultimediaControl.Endpoint(epoch, medium, publicPort == 0 ? listener.getLocalPort() : publicPort,
                fingerprint, bytes);
    }

    public int port() { return listener.getLocalPort(); }
    public synchronized int connected() { return links.size(); }
    public synchronized boolean open() { return !closed; }

    public synchronized void cancel(MultimediaControl.Endpoint endpoint) { tickets.remove(token(endpoint.ticket())); }

    public void revoke(UUID player) {
        Link link;
        synchronized (this) {
            tickets.values().removeIf(permit -> permit.player().equals(player));
            link = links.remove(player);
            if (link != null) link.stopped.set(true);
        }
        if (link != null) link.stop();
    }

    private void accept() {
        while (open()) {
            try {
                var socket = (SSLSocket) listener.accept();
                synchronized (this) {
                    if (closed || !handshakes.tryAcquire()) {
                        closeQuietly(socket);
                        continue;
                    }
                    sockets.add(socket);
                }
                Thread.startVirtualThread(() -> authenticate(socket));
            } catch (IOException failure) {
                close();
            }
        }
    }

    private void authenticate(SSLSocket socket) {
        Link admitted = null;
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5_000);
            socket.startHandshake();
            var in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            if (in.readInt() != MultimediaData.MAGIC) return;
            byte[] ticket = new byte[32];
            in.readFully(ticket);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            socket.setSoTimeout(20_000);
            synchronized (this) {
                var permit = tickets.remove(token(ticket));
                if (closed || permit == null || System.nanoTime() - permit.expires() >= 0
                        || links.size() >= CLIENT_LIMIT || links.containsKey(permit.player())) return;
                admitted = new Link(permit.player(), socket, in, out);
                links.put(permit.player(), admitted);
            }
        } catch (IOException ignored) {
            // Close failed connections without logging credentials or frame contents.
        } finally {
            handshakes.release();
            if (admitted == null) forget(socket);
        }
        if (admitted != null) admitted.run();
    }

    private void forget(SSLSocket socket) {
        synchronized (this) { sockets.remove(socket); }
        closeQuietly(socket);
    }

    private static String token(byte[] bytes) { return Base64.getEncoder().encodeToString(bytes); }

    private static void closeQuietly(Closeable closeable) {
        try { closeable.close(); }
        catch (IOException ignored) { }
    }

    @Override public void close() {
        ArrayList<SSLSocket> snapshot;
        ArrayList<Link> active;
        synchronized (this) {
            if (closed) return;
            closed = true;
            tickets.clear();
            snapshot = new ArrayList<>(sockets);
            active = new ArrayList<>(links.values());
            active.forEach(link -> link.stopped.set(true));
            sockets.clear();
            links.clear();
        }
        closeQuietly(listener);
        active.forEach(Link::stop);
        snapshot.forEach(MultimediaRelay::closeQuietly);
    }

    private final class Link implements MultimediaRouter.Endpoint {
        final UUID player;
        final SSLSocket socket;
        final DataInputStream in;
        final DataOutputStream out;
        final AtomicBoolean stopped = new AtomicBoolean();
        final Map<UUID, Grant> grants = new LinkedHashMap<>();
        final Set<VideoSource> revokedSources = new LinkedHashSet<>();
        final boolean scopedVideoRevocation;
        final boolean typedVideo;
        final boolean supportsBlockScreens;
        final boolean supportsMeshScreens;
        volatile boolean supportsH264;
        List<MultimediaData.Screen> pendingScreens;
        List<MultimediaData.MeshView> pendingMeshScreens;
        final Semaphore ready = new Semaphore(0, false);
        final AtomicBoolean signalled = new AtomicBoolean();
        final LinkedBlockingDeque<MultimediaRouter.Delivery> frames =
                new LinkedBlockingDeque<>(medium == Medium.AUDIO ? 12 : 3);

        Link(UUID player, SSLSocket socket, DataInputStream in, DataOutputStream out) {
            this.player = player;
            this.socket = socket;
            this.in = in;
            this.out = out;
            String protocol = socket.getApplicationProtocol();
            supportsBlockScreens = MultimediaData.supportsBlockScreens(protocol);
            supportsMeshScreens = MultimediaData.supportsMeshScreens(protocol);
            supportsH264 = MultimediaData.H264_PROTOCOL.equals(protocol);
            typedVideo = supportsBlockScreens || MultimediaData.VIDEO_INPUT_PROTOCOL.equals(protocol);
            scopedVideoRevocation = typedVideo || MultimediaData.VIDEO_REVOKE_PROTOCOL.equals(protocol);
        }

        @Override public Provider provider() { return Provider.NATIVE; }
        @Override public void grant(UUID channel, Access access, Format format) {
            queueGrant(channel, access, format, false, 0);
        }

        @Override public boolean supportsH264() { return supportsH264; }

        @Override public void videoGrant(UUID channel, Access access, Set<VideoInput> allowed, Format preferred) {
            int inputs = MultimediaData.videoMask(allowed);
            var presented = new Access(access.publish() && (typedVideo ? inputs != 0 : inputs == MultimediaData.ALL_VIDEO_INPUTS),
                    access.receive());
            queueGrant(channel, presented, preferred, !access.receive(), inputs);
        }

        private void queueGrant(UUID channel, Access access, Format format, boolean resetReceive, int inputs) {
            synchronized (grants) {
                var previous = grants.get(channel);
                // Disconnect a link whose control stream cannot keep up with membership changes.
                if (grants.size() >= 128 && previous == null) {
                    stopped.set(true);
                } else {
                    int continuous = previous == null ? inputs : previous.continuousInputs() & inputs;
                    grants.put(channel, new Grant(access, format,
                            resetReceive || previous != null && previous.resetReceive(), inputs, continuous));
                }
            }
            signal();
        }

        @Override public void revokeVideoSource(UUID channel, UUID source, Access access, Format format) {
            if (!scopedVideoRevocation) {
                // Older viewers discard cached video on a receive-grant change.
                queueGrant(channel, access, format, true, 0);
                return;
            }
            var revoked = new VideoSource(channel, source);
            synchronized (grants) {
                if (revokedSources.size() >= 512 && !revokedSources.contains(revoked)) stopped.set(true);
                else revokedSources.add(revoked);
            }
            signal();
        }

        @Override public void blockScreens(List<MultimediaData.Screen> screens) {
            if (!supportsBlockScreens) return;
            synchronized (grants) { pendingScreens = screens; }
            signal();
        }

        @Override public void meshScreens(List<MultimediaData.MeshView> screens) {
            if (!supportsMeshScreens) return;
            synchronized (grants) { pendingMeshScreens = screens; }
            signal();
        }

        @Override public void offer(MultimediaRouter.Delivery delivery) {
            if (!frames.offerLast(delivery)) {
                frames.pollFirst();
                frames.offerLast(delivery);
            }
            signal();
        }

        void signal() {
            if (signalled.compareAndSet(false, true)) ready.release();
        }

        void stop() {
            stopped.set(true);
            signal();
            router.disconnect(player, medium, this);
            forget(socket);
        }

        void run() {
            try {
                synchronized (router) {
                    if (stopped.get()) return;
                    router.connect(player, medium, this);
                }
                Thread.startVirtualThread(this::write);
                while (!stopped.get()) {
                    switch (in.readUnsignedByte()) {
                        case MultimediaData.PUBLISH -> {
                            UUID channel = MultimediaData.readId(in);
                            boolean share = in.readBoolean();
                            var input = typedVideo ? MultimediaData.readVideoInput(in) : null;
                            var frame = MultimediaData.readFrame(in, medium);
                            if (!stopped.get()) {
                                if (typedVideo) router.publishVideo(player, this, channel, frame, share, input);
                                else router.publishPlayer(player, this, channel, frame, share);
                            }
                        }
                        case MultimediaData.CONTROLS -> {
                            if (medium != Medium.AUDIO) throw new IOException("Unexpected video control");
                            boolean muted = in.readBoolean();
                            boolean deafened = in.readBoolean();
                            synchronized (router) {
                                if (!stopped.get()) router.controls(player, muted, deafened);
                            }
                        }
                        case MultimediaData.VIDEO_JPEG_ONLY -> {
                            if (!supportsH264) throw new IOException("Unexpected video fallback");
                            supportsH264 = false;
                            router.videoFormatsChanged(player, this);
                        }
                        case MultimediaData.KEEPALIVE -> { }
                        default -> throw new IOException("Unexpected client media message");
                    }
                }
            } catch (IOException ignored) {
            } finally {
                stop();
                synchronized (MultimediaRelay.this) { links.remove(player, this); }
            }
        }

        private void writeGrant(UUID channel, Access access, Format format, int inputs) throws IOException {
            MultimediaData.writeGrant(out, channel, access, format);
            if (typedVideo) out.writeByte(inputs);
        }

        void write() {
            try {
                out.writeInt(MultimediaData.MAGIC);
                out.flush();
                while (!stopped.get()) {
                    ready.acquire();
                    signalled.set(false);
                    // Select a frame before draining controls so it cannot overtake its grant or revocation.
                    var frame = frames.pollFirst();
                    Map<UUID, Grant> pending;
                    List<VideoSource> revoked;
                    List<MultimediaData.Screen> screens;
                    List<MultimediaData.MeshView> meshScreens;
                    synchronized (grants) {
                        pending = new LinkedHashMap<>(grants);
                        grants.clear();
                        revoked = List.copyOf(revokedSources);
                        revokedSources.clear();
                        screens = pendingScreens;
                        pendingScreens = null;
                        meshScreens = pendingMeshScreens;
                        pendingMeshScreens = null;
                    }
                    for (var entry : pending.entrySet()) {
                        var grant = entry.getValue();
                        boolean resetReceive = grant.resetReceive() && grant.access().receive();
                        if (resetReceive || typedVideo && grant.continuousInputs() != grant.videoInputs()) {
                            var interim = new Access(typedVideo ? grant.continuousInputs() != 0 : grant.access().publish(),
                                    !resetReceive && grant.access().receive());
                            writeGrant(entry.getKey(), interim, grant.format(), grant.continuousInputs());
                        }
                        writeGrant(entry.getKey(), grant.access(), grant.format(), grant.videoInputs());
                    }
                    for (var source : revoked) MultimediaData.writeVideoRevocation(out, source.channel(), source.source());
                    if (screens != null) MultimediaData.writeScreens(out, screens);
                    if (meshScreens != null) MultimediaData.writeMeshScreens(out, meshScreens);
                    if (frame != null && !stopped.get() && router.canDeliver(player, this, frame))
                        MultimediaData.writeOutput(out, frame);
                    out.flush();
                    if (!frames.isEmpty()) signal();
                }
            } catch (IOException ignored) {
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                stop();
            }
        }
    }
}
