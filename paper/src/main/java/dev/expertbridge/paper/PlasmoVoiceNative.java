package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaData;
import dev.expertbridge.core.MultimediaRouter;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.concentus.OpusApplication;
import org.concentus.OpusDecoder;
import org.concentus.OpusEncoder;

/** Standalone Plasmo 2.1.17 transport. Original clients retain their capture and playback UI. */
final class PlasmoVoiceNative implements ExternalMultimedia, Listener {
    private static final int DATAGRAM_LIMIT = 1_500;
    private static final int OPUS_LIMIT = 1_275;
    private final BridgePlugin plugin;
    private final MultimediaRouter router;
    private final String bind;
    private final int port;
    private final String publicHost;
    private final int publicPort;
    private final long idleNanos;
    private final UUID serverId;
    private final SecureRandom random = new SecureRandom();
    private final PaperCompatibilityPayloads payloads = new PaperCompatibilityPayloads();
    private final ControlAdmission controlAdmission = new ControlAdmission(System::nanoTime);
    private record ClientInfo(RSAPublicKey key, byte[] encodedKey, boolean deafened, boolean muted) { }
    private final Map<UUID, ClientInfo> available = new ConcurrentHashMap<>();
    private final Map<UUID, NativeLink> links = new ConcurrentHashMap<>();
    private final Map<UUID, NativeLink> tokens = new ConcurrentHashMap<>();
    private volatile DatagramSocket socket;
    private long idleSince, failedAt, maintenanceAt;

    PlasmoVoiceNative(BridgePlugin plugin, MultimediaRouter router, String bind, int port, long idleNanos) {
        this.plugin = plugin;
        this.router = router;
        this.bind = bind;
        this.port = port;
        publicHost = plugin.getConfig().getString("multimedia.native.plasmo-public-host", "").strip();
        publicPort = Math.clamp(plugin.getConfig().getInt("multimedia.native.plasmo-public-port"), 0, 65535);
        this.idleNanos = idleNanos;
        var identity = plugin.getServer().getWorldContainer().getAbsolutePath() + "/" + plugin.getServer().getPort();
        serverId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
        var messenger = plugin.getServer().getMessenger();
        messenger.registerIncomingPluginChannel(plugin, PlasmoWire.CHANNEL, this::control);
        messenger.registerOutgoingPluginChannel(plugin, PlasmoWire.CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler public void channelRegistered(PlayerRegisterChannelEvent event) {
        if (PlasmoWire.CHANNEL.equals(event.getChannel()))
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (event.getPlayer().isOnline())
                    requestEnrollment(event.getPlayer());
            });
    }

    private void requestEnrollment(Player player) {
        UUID id = player.getUniqueId();
        if (!controlAdmission.requestEnrollment(id)) return;
        try {
            payloads.send(player, PlasmoWire.CHANNEL, new byte[] { PlasmoWire.REQUEST });
        } catch (RuntimeException failure) {
            controlAdmission.cancelEnrollmentRequest(id);
            throw failure;
        }
    }

    @Override public Provider provider() { return Provider.PLASMO_VOICE; }
    @Override public boolean canConnect(UUID id) { return available.containsKey(id); }
    @Override public String transportStatus() {
        return "native, registered=" + available.size() + ", offered=" + links.size()
                + ", ready=" + links.values().stream().filter(NativeLink::ready).count();
    }

    private void control(String channel, Player player, byte[] payload) {
        UUID id = player.getUniqueId();
        if (!controlAdmission.admit(id, payload.length)) return;
        var link = links.get(id);
        try (var in = new DataInputStream(new ByteArrayInputStream(payload))) {
            switch (in.readUnsignedByte()) {
                case PlasmoWire.PLAYER -> {
                    boolean deafened = in.readBoolean();
                    boolean muted = in.readBoolean();
                    if (!"1.21.11".equals(in.readUTF()) || !in.readUTF().startsWith("2.1.")) return;
                    int size = in.readInt();
                    if (size != in.available() || size < 128 || size > 1_024) return;
                    byte[] encodedKey = in.readNBytes(size);
                    var current = available.get(id);
                    if (current != null && MessageDigest.isEqual(current.encodedKey(), encodedKey)) {
                        available.put(id, new ClientInfo(current.key(), current.encodedKey(), deafened, muted));
                        return;
                    }
                    if (!controlAdmission.claimEnrollment(id)) return;
                    var key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encodedKey));
                    if (key instanceof RSAPublicKey rsa && rsa.getModulus().bitLength() >= 2048
                            && rsa.getModulus().bitLength() <= 4096)
                        available.put(id, new ClientInfo(rsa, encodedKey, deafened, muted));
                }
                case PlasmoWire.STATE -> {
                    if (in.available() != 2) return;
                    boolean deafened = in.readBoolean();
                    boolean muted = in.readBoolean();
                    // A player can change their controls between managed voice rooms.
                    available.computeIfPresent(id, (ignored, client) ->
                            new ClientInfo(client.key(), client.encodedKey(), deafened, muted));
                    if (link != null) {
                        link.deafened = deafened;
                        link.muted = muted;
                    }
                }
                case PlasmoWire.SOURCE_REQUEST -> {
                    if (link != null && in.available() == 16) {
                        UUID stream = MultimediaData.readId(in);
                        var delivery = link.announced.get(stream);
                        if (delivery == null || !router.canDeliver(id, link, delivery)) return;
                        if (delivery.publication().player() != null) {
                            var speaker = Bukkit.getPlayer(delivery.publication().player());
                            if (speaker == null || !player.canSee(speaker)) return;
                            payloads.send(player, PlasmoWire.CHANNEL,
                                    PlasmoWire.source(stream, speaker.getUniqueId(), speaker.getName(), delivery.playerSpeech()));
                        } else payloads.send(player, PlasmoWire.CHANNEL, PlasmoWire.source(stream));
                    }
                }
                default -> { }
            }
        } catch (IOException | GeneralSecurityException ignored) {
            // Invalid plugin messages have no effect on a media route.
        }
    }

    @Override public Link attach(UUID id) {
        var player = Bukkit.getPlayer(id);
        var client = available.get(id);
        var origin = player == null ? null : player.getAddress();
        if (origin == null || origin.getAddress() == null || client == null || links.size() >= 128) return null;
        DatagramSocket relay = socket;
        if (relay == null || relay.isClosed()) {
            long now = System.nanoTime();
            if (failedAt != 0 && now - failedAt < 30_000_000_000L) return null;
            try { relay = new DatagramSocket(new InetSocketAddress(bind, port)); }
            catch (IOException | RuntimeException error) {
                failedAt = now;
                plugin.getLogger().warning("Could not start Plasmo compatibility listener on configured port " + port);
                return null;
            }
            socket = relay;
            var active = relay;
            Thread.startVirtualThread(() -> receive(active));
        }
        try {
            var link = new NativeLink(id, relay, origin.getAddress(), client.key());
            link.deafened = client.deafened();
            link.muted = client.muted();
            link.canSpeak = permitted(player, "pv.activation.proximity");
            link.start();
            links.put(id, link);
            tokens.put(link.token, link);
            try {
                payloads.send(player, PlasmoWire.CHANNEL, PlasmoWire.connect(link.token, publicHost, publicPort == 0 ? relay.getLocalPort() : publicPort));
            } catch (RuntimeException | IOException failure) {
                link.close();
                throw failure;
            }
            return link;
        } catch (GeneralSecurityException | IOException failure) {
            return null;
        }
    }

    private void receive(DatagramSocket relay) {
        var bytes = new byte[DATAGRAM_LIMIT + 1];
        var packet = new DatagramPacket(bytes, bytes.length);
        while (!relay.isClosed()) {
            try {
                packet.setLength(bytes.length);
                relay.receive(packet);
                if (packet.getLength() > DATAGRAM_LIMIT) continue;
                var in = new DataInputStream(new ByteArrayInputStream(bytes, 0, packet.getLength()));
                if (in.readInt() != PlasmoWire.MAGIC) continue;
                int kind = in.readUnsignedByte();
                var link = tokens.get(MultimediaData.readId(in));
                if (link == null || link.relay != relay || !link.admit(packet.getSocketAddress())) continue;
                in.readLong(); // Client clock has no routing authority.
                link.receive(kind, packet.getSocketAddress(), in);
            } catch (IOException ignored) { }
        }
    }

    @Override public void tick(long now) {
        var relay = socket;
        if (relay == null) return;
        if (links.isEmpty()) {
            if (idleSince == 0) idleSince = now;
            if (now - idleSince >= idleNanos) {
                socket = null;
                relay.close();
            }
            return;
        }
        idleSince = 0;
        if (now - maintenanceAt < 1_000_000_000L) return;
        maintenanceAt = now;
        var ping = new ArrayList<NativeLink>();
        var speakers = new ArrayList<PlasmoWire.PlayerInfo>();
        for (var player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (!router.hasVoiceEndpoint(id)) continue;
            var state = available.get(id);
            speakers.add(new PlasmoWire.PlayerInfo(id, player.getName(),
                    state != null && state.deafened(), state != null && state.muted()));
        }
        for (var link : new ArrayList<>(links.values())) {
            var player = Bukkit.getPlayer(link.id);
            if (player == null) {
                playerGone(link.id);
                continue;
            }
            link.canSpeak = permitted(player, "pv.activation.proximity");
            if (link.address != null && now - link.lastSeen >= 10_000_000_000L) {
                playerGone(link.id);
                requestEnrollment(player);
            } else if (link.address != null) {
                if (link.ready()) link.publishRoster(player, speakers);
                ping.add(link);
            }
        }
        if (!ping.isEmpty()) Thread.startVirtualThread(() -> ping.forEach(link -> {
            try { link.sendDatagram(PlasmoWire.PING, out -> out.writeLong(System.currentTimeMillis())); }
            catch (IOException ignored) { }
        }));
    }

    @Override public void playerGone(UUID id) {
        available.remove(id);
        controlAdmission.forget(id);
        var link = links.get(id);
        if (link != null) link.close();
    }

    @Override public void close() {
        var relay = socket;
        socket = null;
        if (relay != null) relay.close();
        links.values().forEach(Link::close);
        available.clear();
        tokens.clear();
        controlAdmission.clear();
    }

    private final class NativeLink extends Link {
        final UUID token = UUID.randomUUID();
        final DatagramSocket relay;
        final InetAddress gameAddress;
        final SecretKeySpec secret;
        final byte[] config;
        final Map<UUID, MultimediaRouter.Delivery> announced = new ConcurrentHashMap<>();
        final LinkedHashMap<StreamKey, PlaybackStream<UUID, OpusEncoder>> streams = new LinkedHashMap<>(16, .75f, true);
        volatile SocketAddress address;
        volatile long lastSeen;
        volatile boolean active, muted, deafened, canSpeak;
        long sequence = -1;
        long packetWindow;
        int packetCount;
        private OpusDecoder decoder;
        private java.util.List<PlasmoWire.PlayerInfo> roster = java.util.List.of();

        private void publishRoster(Player viewer, java.util.List<PlasmoWire.PlayerInfo> speakers) {
            var visible = new ArrayList<PlasmoWire.PlayerInfo>();
            for (var speaker : speakers) {
                var player = Bukkit.getPlayer(speaker.id());
                if (player != null && viewer.canSee(player) && router.voiceAudienceAllows(speaker.id(), id))
                    visible.add(speaker);
            }
            if (roster.equals(visible)) return;
            try {
                payloads.send(viewer, PlasmoWire.CHANNEL, PlasmoWire.players(visible));
                roster = visible;
            } catch (IOException ignored) {
                // Retry a failed roster update on the next maintenance pass.
            }
        }

        NativeLink(UUID id, DatagramSocket relay, InetAddress gameAddress, RSAPublicKey publicKey)
                throws GeneralSecurityException, IOException {
            super(id, PlasmoVoiceNative.this.router, Provider.PLASMO_VOICE);
            this.relay = relay;
            this.gameAddress = gameAddress;
            byte[] key = new byte[16];
            random.nextBytes(key);
            secret = new SecretKeySpec(key, "AES");
            var cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, publicKey);
            config = PlasmoWire.config(serverId, cipher.doFinal(key));
        }

        @Override public boolean ready() { return active; }

        boolean admit(SocketAddress from) {
            if (!(from instanceof InetSocketAddress source) || !gameAddress.equals(source.getAddress())
                    || address != null && !address.equals(from)) return false;
            long now = System.nanoTime();
            if (packetWindow == 0 || now - packetWindow >= 1_000_000_000L) {
                packetWindow = now;
                packetCount = 0;
            }
            return ++packetCount <= 110;
        }

        void receive(int kind, SocketAddress from, DataInputStream in) throws IOException {
            if (kind == PlasmoWire.PING) {
                in.readLong();
                boolean opening = address == null;
                address = from;
                lastSeen = System.nanoTime();
                if (opening) plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (links.get(id) != this || address == null) return;
                    var player = Bukkit.getPlayer(id);
                    if (player == null) return;
                    payloads.send(player, PlasmoWire.CHANNEL, config);
                    payloads.send(player, PlasmoWire.CHANNEL, new byte[] { PlasmoWire.PLAYERS, 0, 0, 0, 0 });
                    active = true;
                });
            } else if (kind == PlasmoWire.MICROPHONE && from.equals(address) && ready() && !deafened && !muted && canSpeak) {
                long next = in.readLong();
                int size = in.readInt();
                if (next <= sequence || size < 32 || size > OPUS_LIMIT + 32 || size + 19 != in.available()) return;
                byte[] encoded = in.readNBytes(size);
                var activation = MultimediaData.readId(in);
                in.readShort();
                boolean stereo = in.readBoolean();
                if (stereo || !activation.equals(PlasmoWire.ACTIVATION)) return;
                sequence = next;
                capture(encoded, false);
            }
        }

        void sendDatagram(int kind, PlasmoWire.Writer payload) throws IOException {
            var target = address;
            if (target == null || links.get(id) != this) return;
            byte[] data = PlasmoWire.encode(out -> {
                out.writeInt(PlasmoWire.MAGIC);
                out.writeByte(kind);
                MultimediaData.writeId(out, token);
                out.writeLong(System.currentTimeMillis());
                payload.write(out);
            });
            relay.send(new DatagramPacket(data, data.length, target));
        }

        @Override short[] decode(byte[] audio, boolean stereo) throws Exception {
            if (!ready() || deafened || muted || !canSpeak) return null;
            var cipher = Cipher.getInstance(PlasmoWire.CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, secret, new IvParameterSpec(audio, 0, 16));
            byte[] opus = cipher.doFinal(audio, 16, audio.length - 16);
            if (decoder == null) decoder = new OpusDecoder(48_000, 1);
            short[] samples = new short[960];
            return decoder.decode(opus, 0, opus.length, samples, 0, samples.length, false) == 960 ? samples : null;
        }

        @Override float playbackGain(MultimediaRouter.Delivery delivery) {
            return delivery.playerSpeech() ? delivery.sourceGain() : delivery.gain();
        }

        @Override void send(MultimediaRouter.Delivery delivery, short[] samples) throws Exception {
            if (!ready() || deafened) return;
            var key = new StreamKey(delivery);
            var stream = streams.get(key);
            if (stream == null) {
                if (streams.size() >= 32) announced.remove(streams.pollFirstEntry().getValue().channel);
                var encoder = new OpusEncoder(48_000, 1, OpusApplication.OPUS_APPLICATION_VOIP);
                encoder.setBitrate(32_000);
                stream = new PlaybackStream<>(UUID.randomUUID(), encoder);
                streams.put(key, stream);
            }
            byte[] opus = new byte[OPUS_LIMIT];
            int size = stream.encoder.encode(samples, 0, 960, opus, 0, opus.length);
            byte[] iv = new byte[16];
            random.nextBytes(iv);
            var cipher = Cipher.getInstance(PlasmoWire.CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, secret, new IvParameterSpec(iv));
            var coded = cipher.doFinal(opus, 0, size);
            UUID source = stream.channel;
            if (!router.canDeliver(id, this, delivery)) return;
            announced.put(source, delivery);
            long sequence = stream.nextSequence();
            sendDatagram(PlasmoWire.AUDIO, out -> {
                out.writeLong(sequence);
                out.writeInt(coded.length + iv.length);
                out.write(iv);
                out.write(coded);
                MultimediaData.writeId(out, source);
                out.writeByte(0);
                out.writeShort(delivery.playerSpeech() ? Math.round(delivery.radius()) : 0);
            });
        }

        @Override void detach() {
            links.remove(id, this);
            tokens.remove(token, this);
        }
        @Override void release() {
            streams.clear();
            announced.clear();
        }
    }

    private static boolean permitted(Player player, String permission) {
        return !player.isPermissionSet(permission) || player.hasPermission(permission);
    }

    /** Owner-thread admission for bounded compatibility parsing and one enrollment per request. */
    static final class ControlAdmission {
        static final int MAX_PAYLOAD_BYTES = 2_300;
        static final int PLAYER_FRAME_BURST = 32;
        static final int PLAYER_FRAME_RATE = 16;
        static final int PLAYER_BYTE_BURST = 32 * 1_024;
        static final int PLAYER_BYTE_RATE = 16 * 1_024;
        static final int GLOBAL_FRAME_BURST = 256;
        static final int GLOBAL_FRAME_RATE = 64;
        static final int GLOBAL_BYTE_BURST = 256 * 1_024;
        static final int GLOBAL_BYTE_RATE = 128 * 1_024;

        private final LongSupplier clock;
        private final Bucket global;
        private final Map<UUID, Bucket> players = new HashMap<>();
        private final Set<UUID> requested = new HashSet<>();
        private final Set<UUID> enrolled = new HashSet<>();

        ControlAdmission(LongSupplier clock) {
            this.clock = Objects.requireNonNull(clock);
            global = new Bucket(clock.getAsLong(), GLOBAL_FRAME_BURST, GLOBAL_FRAME_RATE,
                    GLOBAL_BYTE_BURST, GLOBAL_BYTE_RATE);
        }

        synchronized boolean admit(UUID player, int bytes) {
            if (bytes < 1 || bytes > MAX_PAYLOAD_BYTES) return false;
            long now = clock.getAsLong();
            var local = players.computeIfAbsent(player, ignored ->
                    new Bucket(now, PLAYER_FRAME_BURST, PLAYER_FRAME_RATE,
                            PLAYER_BYTE_BURST, PLAYER_BYTE_RATE));
            global.refill(now);
            local.refill(now);
            if (!global.has(bytes) || !local.has(bytes)) return false;
            global.take(bytes);
            local.take(bytes);
            return true;
        }

        synchronized boolean requestEnrollment(UUID player) {
            if (requested.contains(player) || enrolled.contains(player)) return false;
            requested.add(player);
            return true;
        }

        synchronized void cancelEnrollmentRequest(UUID player) {
            requested.remove(player);
        }

        synchronized boolean claimEnrollment(UUID player) {
            if (!requested.remove(player)) return false;
            enrolled.add(player);
            return true;
        }

        synchronized void forget(UUID player) {
            players.remove(player);
            requested.remove(player);
            enrolled.remove(player);
        }

        synchronized void clear() {
            players.clear();
            requested.clear();
            enrolled.clear();
        }

        private static final class Bucket {
            private final int frameCapacity;
            private final int frameRate;
            private final int byteCapacity;
            private final int byteRate;
            private double frames;
            private double bytes;
            private long updatedAt;

            Bucket(long now, int frameCapacity, int frameRate, int byteCapacity, int byteRate) {
                this.frameCapacity = frameCapacity;
                this.frameRate = frameRate;
                this.byteCapacity = byteCapacity;
                this.byteRate = byteRate;
                frames = frameCapacity;
                bytes = byteCapacity;
                updatedAt = now;
            }

            void refill(long now) {
                long elapsed = now - updatedAt;
                if (elapsed <= 0) return;
                double seconds = elapsed / 1_000_000_000.0;
                frames = Math.min(frameCapacity, frames + seconds * frameRate);
                bytes = Math.min(byteCapacity, bytes + seconds * byteRate);
                updatedAt = now;
            }

            boolean has(int requestedBytes) {
                return frames >= 1 && bytes >= requestedBytes;
            }

            void take(int requestedBytes) {
                frames--;
                bytes -= requestedBytes;
            }
        }
    }
}
