package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaData;
import dev.expertbridge.core.MultimediaRouter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.concentus.OpusApplication;
import org.concentus.OpusDecoder;
import org.concentus.OpusEncoder;

/** Standalone SVC protocol 20 transport. Bridge channels own all routing and membership. */
final class SimpleVoiceNative implements ExternalMultimedia {
    private static final String REQUEST = "voicechat:request_secret";
    private static final String SECRET = "voicechat:secret";
    private static final String STATE = "voicechat:update_state";
    private static final int VERSION = 20;
    private static final int MAX_PACKET = 1_500;
    private static final int MAX_OPUS = 1_275;
    private static final int MAGIC = 255;
    private static final int MIC = 1, PLAYER_AUDIO = 2, AUDIO = 3, AUTH = 5, AUTH_ACK = 6, KEEPALIVE = 8, CHECK = 9, CHECK_ACK = 10;

    private final BridgePlugin plugin;
    private final MultimediaRouter router;
    private final SimpleVoiceSequences sequences = new SimpleVoiceSequences();
    private final String bind;
    private final int port;
    private final String publicHost;
    private final int publicPort;
    private final long idleNanos;
    private final SecureRandom random = new SecureRandom();
    private final PaperCompatibilityPayloads payloads = new PaperCompatibilityPayloads();
    private final Set<UUID> requested = ConcurrentHashMap.newKeySet();
    private final Set<UUID> disabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, NativeLink> links = new ConcurrentHashMap<>();
    private final SimpleVoiceGroups groups;
    private volatile DatagramSocket socket;
    private long idleSince;
    private long keptAt;
    private long failedAt;

    SimpleVoiceNative(BridgePlugin plugin, MultimediaRouter router, String bind, int port, long idleNanos,
                      boolean enableGroups) {
        this.plugin = plugin;
        this.router = router;
        this.bind = bind;
        this.port = port;
        publicHost = plugin.getConfig().getString("multimedia.native.svc-public-host", "").strip();
        publicPort = Math.clamp(plugin.getConfig().getInt("multimedia.native.svc-public-port"), 0, 65535);
        this.idleNanos = idleNanos;
        var messenger = plugin.getServer().getMessenger();
        messenger.registerIncomingPluginChannel(plugin, REQUEST, this::request);
        messenger.registerIncomingPluginChannel(plugin, STATE, this::request);
        messenger.registerOutgoingPluginChannel(plugin, SECRET);
        groups = enableGroups ? new SimpleVoiceGroups(plugin, router, payloads, links::get, disabled::contains) : null;
    }

    @Override public Provider provider() { return Provider.SIMPLE_VOICE_CHAT; }
    @Override public boolean canConnect(UUID id) { return requested.contains(id); }
    @Override public String transportStatus() {
        return "native, requested=" + requested.size() + ", disabled=" + disabled.size()
                + ", offered=" + links.size() + ", authenticated="
                + links.values().stream().filter(link -> link.address != null).count() + ", ready="
                + links.values().stream().filter(NativeLink::ready).count();
    }

    private void request(String channel, Player player, byte[] payload) {
        UUID id = player.getUniqueId();
        if (channel.equals(STATE) && payload.length == 1 && requested.contains(id)) {
            if (payload[0] == 0) disabled.remove(id);
            else disabled.add(id);
        }
        if (!channel.equals(REQUEST) || payload.length != 4 || java.nio.ByteBuffer.wrap(payload).getInt() != VERSION) return;
        requested.add(id);
        var link = links.get(id);
        if (link != null) sendSecret(player, link);
    }

    private void sendSecret(Player player, NativeLink link) {
        try {
            var bytes = new ByteArrayOutputStream(48);
            var out = new DataOutputStream(bytes);
            out.write(link.key);
            out.writeInt(publicPort == 0 ? link.socket.getLocalPort() : publicPort);
            MultimediaData.writeId(out, player.getUniqueId());
            out.writeByte(0); // Opus VOIP tuning.
            out.writeInt(1_024);
            out.writeDouble(48);
            out.writeInt(1_000);
            out.writeBoolean(groups != null);
            byte[] host = publicHost.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            writeSize(out, host.length);
            out.write(host);
            out.writeBoolean(false); // No request to enable client recording.
            payloads.send(player, SECRET, bytes.toByteArray());
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    @Override public Link attach(UUID id) {
        var player = Bukkit.getPlayer(id);
        if (!canConnect(id) || player == null || links.size() >= 128) return null;
        DatagramSocket relay = socket;
        if (relay == null || relay.isClosed()) {
            long now = System.nanoTime();
            if (failedAt != 0 && now - failedAt < 30_000_000_000L) return null;
            try {
                relay = new DatagramSocket(new InetSocketAddress(bind, port));
            } catch (IOException | RuntimeException error) {
                failedAt = now;
                plugin.getLogger().warning("Could not start SVC compatibility listener on configured port " + port);
                return null;
            }
            socket = relay;
            var active = relay;
            Thread.startVirtualThread(() -> receive(active));
        }
        var origin = player.getAddress();
        if (origin == null || origin.getAddress() == null) return null;
        var link = new NativeLink(id, relay, origin.getAddress());
        link.updatePermissions(player);
        link.start();
        links.put(id, link);
        try {
            sendSecret(player, link);
            return link;
        } catch (RuntimeException error) {
            link.close();
            throw error;
        }
    }

    private void receive(DatagramSocket relay) {
        var data = new byte[MAX_PACKET + 1];
        var packet = new DatagramPacket(data, data.length);
        while (!relay.isClosed()) {
            try {
                packet.setLength(data.length);
                relay.receive(packet);
                if (packet.getLength() > MAX_PACKET) continue;
                var input = new DataInputStream(new ByteArrayInputStream(data, 0, packet.getLength()));
                if (input.readUnsignedByte() != MAGIC) continue;
                var link = links.get(MultimediaData.readId(input));
                if (link == null || link.socket != relay || !link.admit(packet.getSocketAddress(), System.nanoTime())) continue;
                int size = readSize(input, MAX_PACKET);
                if (size != input.available() || size < 29) continue;
                byte[] encrypted = input.readNBytes(size);
                link.receive(packet.getSocketAddress(), encrypted);
            } catch (IOException | GeneralSecurityException ignored) {
                // Invalid datagrams and closed sockets have no authority over media state.
            }
        }
    }

    @Override public void tick(long now) {
        var relay = socket;
        if (relay == null) return;
        if (links.isEmpty()) {
            if (groups != null) groups.tick(Set.of());
            if (idleSince == 0) idleSince = now;
            if (now - idleSince >= idleNanos) {
                socket = null;
                relay.close();
            }
            return;
        }
        idleSince = 0;
        if (now - keptAt < 1_000_000_000L) return;
        keptAt = now;
        for (var link : new ArrayList<>(links.values())) {
            var player = Bukkit.getPlayer(link.id);
            if (player == null) {
                playerGone(link.id);
                continue;
            }
            link.updatePermissions(player);
            if (link.address == null || now - link.lastSeen >= 10_000_000_000L) {
                if (link.address != null) {
                    link.checked = false;
                    link.address = null;
                    sendSecret(player, link);
                }
                continue;
            }
            Thread.startVirtualThread(() -> {
                try { link.send(new byte[] { KEEPALIVE }); }
                catch (GeneralSecurityException | IOException ignored) { }
            });
        }
        if (groups != null) groups.tick(links.keySet());
    }

    @Override public void playerGone(UUID id) {
        sequences.remove(id);
        if (groups != null) groups.reset(id);
        requested.remove(id);
        disabled.remove(id);
        var link = links.get(id);
        if (link != null) link.close();
    }

    @Override public void close() {
        sequences.clear();
        if (groups != null) groups.close();
        var relay = socket;
        socket = null;
        if (relay != null) relay.close();
        links.values().forEach(Link::close);
        requested.clear();
        disabled.clear();
    }

    private final class NativeLink extends Link {
        final DatagramSocket socket;
        final java.net.InetAddress gameAddress;
        final byte[] key = new byte[16];
        final SecretKeySpec secret;
        final LinkedHashMap<StreamKey, PlaybackStream<UUID, OpusEncoder>> streams = new LinkedHashMap<>(16, .75f, true);
        volatile SocketAddress address;
        volatile long lastSeen;
        volatile boolean checked, canSpeak, canListen;
        private long packetWindow, sequence = -1;
        private int packetCount;
        private final SimpleVoiceSequences.Receiver outgoing;
        private OpusDecoder decoder;

        NativeLink(UUID id, DatagramSocket socket, java.net.InetAddress gameAddress) {
            super(id, SimpleVoiceNative.this.router, Provider.SIMPLE_VOICE_CHAT);
            outgoing = sequences.receiver(id);
            this.socket = socket;
            this.gameAddress = gameAddress;
            random.nextBytes(key);
            secret = new SecretKeySpec(key, "AES");
        }

        @Override public boolean ready() { return checked; }

        void updatePermissions(Player player) {
            canSpeak = permitted(player, "voicechat.speak");
            canListen = permitted(player, "voicechat.listen");
        }

        boolean admit(SocketAddress from, long now) {
            if (!(from instanceof InetSocketAddress udp) || !gameAddress.equals(udp.getAddress())) return false;
            if (address != null && !address.equals(from)) return false;
            if (packetWindow == 0 || now - packetWindow >= 1_000_000_000L) {
                packetWindow = now;
                packetCount = 0;
            }
            return ++packetCount <= 110;
        }

        void receive(SocketAddress source, byte[] encrypted) throws GeneralSecurityException, IOException {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, encrypted, 0, 12));
            var in = new DataInputStream(new ByteArrayInputStream(cipher.doFinal(encrypted, 12, encrypted.length - 12)));
            int kind = in.readUnsignedByte();
            if (links.get(id) != this) return;
            if (kind == AUTH) {
                if (in.available() != 32 || !id.equals(MultimediaData.readId(in)) || !MessageDigest.isEqual(key, in.readNBytes(16))) return;
                address = source;
                lastSeen = System.nanoTime();
                send(new byte[] { AUTH_ACK });
                return;
            }
            if (!source.equals(address)) return;
            if (kind == CHECK && in.available() == 0) {
                lastSeen = System.nanoTime();
                checked = true;
                send(new byte[] { CHECK_ACK });
            } else if (checked && kind == KEEPALIVE && in.available() == 0) {
                lastSeen = System.nanoTime();
            } else if (ready() && !disabled.contains(id) && canSpeak && kind == MIC) {
                int size = readSize(in, MAX_OPUS);
                if (size < 1 || size + 9 != in.available()) return;
                var opus = in.readNBytes(size);
                long next = in.readLong();
                in.readBoolean();
                if (next <= sequence) return;
                sequence = next;
                capture(opus, false);
            }
        }

        void send(byte[] payload) throws GeneralSecurityException, IOException {
            SocketAddress target = address;
            if (target == null || links.get(id) != this) return;
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secret, new GCMParameterSpec(128, nonce));
            var encrypted = cipher.doFinal(payload);
            var buffer = new ByteArrayOutputStream();
            var out = new DataOutputStream(buffer);
            out.writeByte(MAGIC);
            writeSize(out, nonce.length + encrypted.length);
            out.write(nonce);
            out.write(encrypted);
            var bytes = buffer.toByteArray();
            socket.send(new DatagramPacket(bytes, bytes.length, target));
        }

        @Override short[] decode(byte[] audio, boolean stereo) throws Exception {
            if (!canSpeak || !ready() || disabled.contains(id)) return null;
            if (decoder == null) decoder = new OpusDecoder(48_000, 1);
            short[] samples = new short[960];
            return decoder.decode(audio, 0, audio.length, samples, 0, samples.length, false) == 960 ? samples : null;
        }

        @Override float playbackGain(MultimediaRouter.Delivery delivery) {
            return delivery.playerSpeech() ? delivery.sourceGain() : delivery.gain();
        }

        @Override void send(MultimediaRouter.Delivery delivery, short[] samples) throws Exception {
            if (!canListen || !ready() || disabled.contains(id)) return;
            var publication = delivery.publication();
            var key = StreamKey.simpleVoice(delivery);
            var stream = streams.get(key);
            if (stream == null) {
                if (streams.size() >= 32) streams.pollFirstEntry();
                var encoder = new OpusEncoder(48_000, 1, OpusApplication.OPUS_APPLICATION_VOIP);
                encoder.setBitrate(32_000);
                UUID channelId = publication.player() != null ? publication.player() : UUID.randomUUID();
                stream = new PlaybackStream<>(channelId, encoder);
                streams.put(key, stream);
            }
            var coded = new byte[MAX_OPUS];
            int size = stream.encoder.encode(samples, 0, 960, coded, 0, coded.length);
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(delivery.playerSpeech() ? PLAYER_AUDIO : AUDIO);
            MultimediaData.writeId(out, stream.channel);
            MultimediaData.writeId(out, publication.source());
            writeSize(out, size);
            out.write(coded, 0, size);
            out.writeLong(outgoing.next(stream.channel));
            if (delivery.playerSpeech()) out.writeFloat(delivery.radius());
            out.writeByte(0);
            if (router.canDeliver(id, this, delivery)) send(bytes.toByteArray());
        }

        @Override void release() { streams.clear(); }
        @Override void detach() {
            if (links.remove(id, this) && groups != null) groups.reset(id);
        }
    }

    private static boolean permitted(Player player, String permission) {
        return !player.isPermissionSet(permission) || player.hasPermission(permission);
    }

    private static int readSize(DataInputStream in, int max) throws IOException {
        int size = in.readUnsignedByte();
        if (size >= 128) size = (size & 127) | (in.readUnsignedByte() << 7);
        if (size > max) throw new IOException("SVC payload exceeds bounds");
        return size;
    }

    private static void writeSize(DataOutputStream out, int size) throws IOException {
        if (size >= 128) {
            out.writeByte((size & 127) | 128);
            out.writeByte(size >>> 7);
        } else out.writeByte(size);
    }
}
