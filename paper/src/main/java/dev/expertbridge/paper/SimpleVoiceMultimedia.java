package dev.expertbridge.paper;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.events.EntitySoundPacketEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.LocationalSoundPacketEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.SoundPacketEvent;
import de.maxhenkel.voicechat.api.events.StaticSoundPacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaRouter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class SimpleVoiceMultimedia implements ExternalMultimedia, VoicechatPlugin {
    private final MultimediaRouter router;
    private final SimpleVoiceSequences sequences = new SimpleVoiceSequences();
    private final Map<UUID, SimpleLink> links = new ConcurrentHashMap<>();
    private final boolean packetFactory;
    private volatile VoicechatServerApi api;
    private volatile boolean closed;

    static ExternalMultimedia register(BridgePlugin plugin, MultimediaRouter router) {
        var service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) throw new IllegalStateException("Simple Voice Chat service unavailable");
        var integration = new SimpleVoiceMultimedia(router);
        service.registerPlugin(integration);
        return integration;
    }

    private SimpleVoiceMultimedia(MultimediaRouter router) {
        this.router = router;
        packetFactory = hasPacketFactory();
    }

    private static boolean hasPacketFactory() {
        try {
            VoicechatServerApi.class.getMethod("createPacket");
            return true;
        } catch (NoSuchMethodException olderApi) {
            return false;
        }
    }
    @Override public String getPluginId() { return "expertbridge"; }
    @Override public Provider provider() { return Provider.SIMPLE_VOICE_CHAT; }

    @Override public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
            if (!closed) api = event.getVoicechat();
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> {
            api = null;
            links.values().forEach(Link::close);
        });
        registration.registerEvent(MicrophonePacketEvent.class, this::microphone);
        registration.registerEvent(StaticSoundPacketEvent.class, this::isolate);
        registration.registerEvent(EntitySoundPacketEvent.class, this::isolate);
        registration.registerEvent(LocationalSoundPacketEvent.class, this::isolate);
    }

    private void microphone(MicrophonePacketEvent event) {
        var connection = event.getSenderConnection();
        if (event.isCancelled() || connection == null) return;
        UUID id = connection.getPlayer().getUuid();
        var link = links.get(id);
        if (link != null && (link.capture(event.getPacket().getOpusEncodedData(), false)
                || router.inManagedVoiceCall(id, link))) event.cancel();
    }

    private void isolate(SoundPacketEvent<?> event) {
        var receiver = event.getReceiverConnection();
        if (closed || receiver == null || event.isCancelled()) return;
        UUID receiverId = receiver.getPlayer().getUuid();
        var sender = event.getSenderConnection();
        if (sender != null && !router.voiceAudienceAllows(sender.getPlayer().getUuid(), receiverId)
                || !SoundPacketEvent.SOURCE_PLUGIN.equals(event.getSource())
                    && (sender == null || links.containsKey(receiverId))) event.cancel();
    }

    private static boolean active(VoicechatConnection link) {
        return link != null && link.isInstalled() && link.isConnected();
    }

    @Override public boolean canConnect(UUID id) {
        var current = api;
        return current != null && active(current.getConnectionOf(id));
    }

    @Override public Link attach(UUID id) {
        var current = api;
        if (current == null || !active(current.getConnectionOf(id))) return null;
        var link = new SimpleLink(id, current);
        links.put(id, link);
        link.start();
        return link;
    }

    @Override public void playerGone(UUID id) { sequences.remove(id); }

    @Override public void close() {
        sequences.clear();
        closed = true;
        api = null;
        links.values().forEach(Link::close);
    }

    private record SimpleStream(PlaybackStream<UUID, OpusEncoder> playback, StaticAudioChannel legacyChannel) {
        void close() {
            playback.encoder.close();
            if (legacyChannel != null) legacyChannel.clearTargets();
        }
    }

    private final class SimpleLink extends Link {
        private final VoicechatServerApi service;
        private final LinkedHashMap<StreamKey, SimpleStream> encoders = new LinkedHashMap<>(16, .75f, true);
        private final SimpleVoiceSequences.Receiver outgoing;
        private OpusDecoder decoder;

        SimpleLink(UUID id, VoicechatServerApi service) {
            super(id, SimpleVoiceMultimedia.this.router, Provider.SIMPLE_VOICE_CHAT);
            outgoing = sequences.receiver(id);
            this.service = service;
        }

        @Override short[] decode(byte[] audio, boolean stereo) {
            var sender = service.getConnectionOf(id);
            if (!active(sender) || sender.isDisabled()) return null;
            if (decoder == null) decoder = service.createDecoder();
            return decoder.decode(audio);
        }

        @Override float playbackGain(MultimediaRouter.Delivery delivery) {
            return packetFactory && delivery.playerSpeech() ? delivery.sourceGain() : delivery.gain();
        }

        @Override void send(MultimediaRouter.Delivery delivery, short[] samples) {
            var receiver = service.getConnectionOf(id);
            if (!active(receiver) || receiver.isDisabled()) return;
            var publication = delivery.publication();
            var key = StreamKey.simpleVoice(delivery);
            var stream = encoders.get(key);
            if (stream == null) {
                if (encoders.size() >= 32) encoders.pollFirstEntry().getValue().close();
                UUID channelId = publication.player() != null ? publication.player() : UUID.randomUUID();
                StaticAudioChannel legacyChannel = null;
                if (!packetFactory) {
                    legacyChannel = service.createStaticAudioChannel(channelId);
                    if (legacyChannel == null) return;
                    legacyChannel.setBypassGroupIsolation(true);
                    legacyChannel.addTarget(receiver);
                }
                stream = new SimpleStream(new PlaybackStream<>(channelId, service.createEncoder()), legacyChannel);
                encoders.put(key, stream);
            }
            var playback = stream.playback();
            byte[] encoded = playback.encoder.encode(samples);
            if (!router.canDeliver(id, this, delivery)) return;
            if (stream.legacyChannel() != null) {
                stream.legacyChannel().send(encoded);
                return;
            }
            if (delivery.playerSpeech()) {
                var packet = service.createPacket().entitySoundPacketBuilder().channelId(playback.channel)
                        .sender(publication.player()).entityUuid(publication.player()).whispering(false)
                        .distance(delivery.radius()).opusEncodedData(encoded).sequenceNumber(outgoing.next(playback.channel)).build();
                service.sendEntitySoundPacketTo(receiver, packet);
                return;
            }
            var packet = service.createPacket().staticSoundPacketBuilder().channelId(playback.channel)
                    .sender(publication.source()).opusEncodedData(encoded).sequenceNumber(outgoing.next(playback.channel)).build();
            service.sendStaticSoundPacketTo(receiver, packet);
        }

        @Override void release() {
            if (decoder != null) decoder.close();
            encoders.values().forEach(SimpleStream::close);
        }
        @Override void detach() { links.remove(id, this); }
    }
}
