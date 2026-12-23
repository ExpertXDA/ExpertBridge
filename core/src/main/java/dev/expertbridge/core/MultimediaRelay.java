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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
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
    private static final long TICKET_REOFFER = Duration.ofMillis(1500).toNanos();
    private static final long SOURCE_WINDOW = Duration.ofSeconds(5).toNanos();
    private static final int CLIENT_LIMIT = 128;
    private static final int HANDSHAKE_LIMIT = 16;
    private static final int SOURCE_HANDSHAKE_LIMIT = 4;
    private static final int SOURCE_ATTEMPT_LIMIT = 16;
    private static final int HANDSHAKE_DEADLINE_MILLIS = 5_000;
    private static final long HANDSHAKE_DEADLINE = Duration.ofMillis(HANDSHAKE_DEADLINE_MILLIS).toNanos();
    private record Permit(UUID player, long epoch, String source, long expires, long offeredAt) { }
    private record Grant(Access access, Format format, boolean resetReceive, int videoInputs, int continuousInputs) { }
    private record VideoSource(UUID channel, UUID source) { }

    private static final class Admission {
        long windowStart;
        int attempts;
        int active;
    }

    private final MultimediaRouter router;
    private final Medium medium;
    private final byte[] fingerprint;
    private final SSLServerSocket listener;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Permit> tickets = new HashMap<>();
    private final Map<UUID, Link> links = new HashMap<>();
    private final Set<SSLSocket> sockets = new HashSet<>();
    private final Map<String, Admission> admissions = new HashMap<>();
    private final Semaphore handshakes = new Semaphore(HANDSHAKE_LIMIT);
    private long ineligibleHandshakes;
    private long sourceLimitedHandshakes;
    private long rateLimitedHandshakes;
    private long saturatedHandshakes;
    private long deadlineClosedHandshakes;
    private boolean closed;

    public MultimediaRelay(MultimediaRouter router, Medium medium, SSLContext context, byte[] fingerprint,
                           InetSocketAddress bind) throws IOException {
        this.router = router;
        this.medium = medium;
        this.fingerprint = fingerprint.clone();
        listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        try {
            listener.setEnabledProtocols(new String[] { "TLSv1.3" });
            var parameters = listener.getSSLParameters();
            parameters.setApplicationProtocols(medium == Medium.AUDIO ? new String[] { MultimediaData.PCM48_PROTOCOL }
                    : new String[] { MultimediaData.H264_PROTOCOL, MultimediaData.MESH_SCREEN_PROTOCOL, MultimediaData.BLOCK_SCREEN_PROTOCOL,
                            MultimediaData.VIDEO_INPUT_PROTOCOL, MultimediaData.VIDEO_REVOKE_PROTOCOL });
            listener.setSSLParameters(parameters);
            listener.bind(bind, 32);
        } catch (IOException | RuntimeException error) {
            closeQuietly(listener);
            throw error;
        }
        Thread.startVirtualThread(this::accept);
    }

    public synchronized MultimediaControl.Endpoint offer(UUID player, long epoch, int publicPort, InetAddress source) {
        if (source == null) return null;
        long now = System.nanoTime();
        tickets.entrySet().removeIf(entry -> now - entry.getValue().expires() >= 0);
        if (closed || links.size() >= CLIENT_LIMIT || links.containsKey(player)) return null;
        String origin = source(source);
        var iterator = tickets.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var permit = entry.getValue();
            if (!permit.player().equals(player)) continue;
            if (permit.epoch() != epoch || !permit.source().equals(origin)) {
                iterator.remove();
                break;
            }
            // A connection can fail before the client presents its ticket. Reoffer the same
            // one-use ticket so a retry neither extends expiry nor adds another valid ticket.
            if (now - permit.offeredAt() < TICKET_REOFFER) return null;
            entry.setValue(new Permit(player, epoch, origin, permit.expires(), now));
            return endpoint(epoch, publicPort, Base64.getDecoder().decode(entry.getKey()));
        }
        if (tickets.size() >= CLIENT_LIMIT) return null;
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        tickets.put(token(bytes), new Permit(player, epoch, origin, now + TICKET_LIFETIME, now));
        return endpoint(epoch, publicPort, bytes);
    }

    private MultimediaControl.Endpoint endpoint(long epoch, int publicPort, byte[] bytes) {
        return new MultimediaControl.Endpoint(epoch, medium, publicPort == 0 ? listener.getLocalPort() : publicPort,
                fingerprint, bytes);
    }

    public int port() { return listener.getLocalPort(); }
    public synchronized int connected() { return links.size(); }
    public synchronized boolean open() { return !closed; }

    public synchronized Map<String, Long> diagnostics() {
        return Map.of(
                "activeHandshakes", (long) (HANDSHAKE_LIMIT - handshakes.availablePermits()),
                "ineligibleHandshakes", ineligibleHandshakes,
                "sourceLimitedHandshakes", sourceLimitedHandshakes,
                "rateLimitedHandshakes", rateLimitedHandshakes,
                "saturatedHandshakes", saturatedHandshakes,
                "deadlineClosedHandshakes", deadlineClosedHandshakes);
    }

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
                String source = acquire(socket);
                if (source == null) {
                    closeQuietly(socket);
                    continue;
                }
                try {
                    long deadline = System.nanoTime() + HANDSHAKE_DEADLINE;
                    Thread.startVirtualThread(() -> authenticate(socket, source, deadline));
                } catch (RuntimeException failure) {
                    release(source);
                    forget(socket);
                }
            } catch (IOException failure) {
                close();
            }
        }
    }

    private synchronized String acquire(SSLSocket socket) {
        if (closed || !(socket.getRemoteSocketAddress() instanceof InetSocketAddress remote)
                || remote.getAddress() == null) return null;
        long now = System.nanoTime();
        tickets.entrySet().removeIf(entry -> now - entry.getValue().expires() >= 0);
        admissions.entrySet().removeIf(entry -> entry.getValue().active == 0
                && now - entry.getValue().windowStart >= SOURCE_WINDOW);
        String source = source(remote.getAddress());
        long eligible = tickets.values().stream().filter(permit -> permit.source().equals(source)).count();
        if (eligible == 0) {
            ineligibleHandshakes++;
            return null;
        }
        var admission = admissions.computeIfAbsent(source, ignored -> new Admission());
        if (admission.attempts == 0 || now - admission.windowStart >= SOURCE_WINDOW) {
            admission.windowStart = now;
            admission.attempts = 0;
        }
        if (admission.attempts >= SOURCE_ATTEMPT_LIMIT) {
            rateLimitedHandshakes++;
            return null;
        }
        admission.attempts++;
        if (admission.active >= Math.min(SOURCE_HANDSHAKE_LIMIT, eligible)) {
            sourceLimitedHandshakes++;
            return null;
        }
        if (!handshakes.tryAcquire()) {
            saturatedHandshakes++;
            return null;
        }
        admission.active++;
        sockets.add(socket);
        return source;
    }

    private void authenticate(SSLSocket socket, String source, long deadlineAt) {
        Link admitted = null;
        var pending = new AtomicBoolean(true);
        Thread deadline = null;
        try {
            deadline = Thread.startVirtualThread(() -> {
                try { sleepUntil(deadlineAt); }
                catch (InterruptedException finished) { return; }
                if (!pending.compareAndSet(true, false)) return;
                synchronized (this) { deadlineClosedHandshakes++; }
                closeQuietly(socket);
            });
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HANDSHAKE_DEADLINE_MILLIS);
            socket.startHandshake();
            var in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            if (in.readInt() != MultimediaData.MAGIC) return;
            byte[] ticket = new byte[32];
            in.readFully(ticket);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            socket.setSoTimeout(20_000);
            synchronized (this) {
                if (!pending.compareAndSet(true, false)) return;
                String ticketToken = token(ticket);
                var permit = tickets.get(ticketToken);
                if (permit == null || !permit.source().equals(source)) return;
                tickets.remove(ticketToken);
                if (closed || System.nanoTime() - permit.expires() >= 0
                        || links.size() >= CLIENT_LIMIT || links.containsKey(permit.player())) return;
                admitted = new Link(permit.player(), socket, in, out);
                links.put(permit.player(), admitted);
            }
        } catch (IOException ignored) {
            // Close failed connections without logging credentials or frame contents.
        } finally {
            pending.set(false);
            if (deadline != null) deadline.interrupt();
            release(source);
            if (admitted == null) forget(socket);
        }
        if (admitted != null) admitted.run();
    }

    private synchronized void release(String source) {
        handshakes.release();
        var admission = admissions.get(source);
        if (admission == null) return;
        admission.active--;
        if (admission.active == 0 && System.nanoTime() - admission.windowStart >= SOURCE_WINDOW)
            admissions.remove(source);
    }

    private void forget(SSLSocket socket) {
        synchronized (this) { sockets.remove(socket); }
        closeQuietly(socket);
    }

    private static String token(byte[] bytes) { return Base64.getEncoder().encodeToString(bytes); }

    private static void sleepUntil(long deadline) throws InterruptedException {
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) return;
            Thread.sleep(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
        }
    }

    private static String source(InetAddress address) {
        byte[] bytes = address.getAddress();
        // Treat one IPv6 /64 as a source so address rotation cannot bypass admission limits.
        if (bytes.length == 16) bytes = Arrays.copyOf(bytes, 8);
        return Base64.getEncoder().encodeToString(bytes);
    }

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
        final boolean supportsPcm48;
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
            supportsPcm48 = MultimediaData.PCM48_PROTOCOL.equals(protocol);
            typedVideo = supportsBlockScreens || MultimediaData.VIDEO_INPUT_PROTOCOL.equals(protocol);
            scopedVideoRevocation = typedVideo || MultimediaData.VIDEO_REVOKE_PROTOCOL.equals(protocol);
        }

        @Override public Provider provider() { return Provider.NATIVE; }
        @Override public void grant(UUID channel, Access access, Format format) {
            queueGrant(channel, access, format, false, 0);
        }

        @Override public boolean supportsH264() { return supportsH264; }
        @Override public boolean supportsPcm48() { return supportsPcm48; }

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
