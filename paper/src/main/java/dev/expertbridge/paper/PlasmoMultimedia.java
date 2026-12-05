package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaRouter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.audio.codec.AudioDecoder;
import su.plo.voice.api.audio.codec.AudioEncoder;
import su.plo.voice.api.event.EventPriority;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.capture.ServerActivation;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.source.ServerDirectSource;
import su.plo.voice.api.server.event.audio.capture.PlayerServerActivationEvent;
import su.plo.voice.api.server.player.VoicePlayer;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;

@Addon(id = "expertbridge", name = "ExpertBridge", version = "4.0", authors = {"ExpertX_DA"})
final class PlasmoMultimedia implements ExternalMultimedia, AddonInitializer {
    private final MultimediaRouter router;
    private final Map<UUID, PlasmoLink> links = new ConcurrentHashMap<>();
    @InjectPlasmoVoice private PlasmoVoiceServer injected;
    private volatile PlasmoVoiceServer server;

    static ExternalMultimedia register(MultimediaRouter router) {
        var integration = new PlasmoMultimedia(router);
        PlasmoVoiceServer.getAddonsLoader().load(integration);
        return integration;
    }

    private PlasmoMultimedia(MultimediaRouter router) { this.router = router; }
    @Override public Provider provider() { return Provider.PLASMO_VOICE; }

    @Override public void onAddonInitialize() {
        server = injected;
        server.getEventBus().register(this, PlayerServerActivationEvent.class, EventPriority.LOWEST, this::microphone);
    }

    private void microphone(PlayerServerActivationEvent event) {
        var player = event.getPlayer();
        if (!PlasmoWire.ACTIVATION.equals(event.getActivation().getId())
                || event.getResult() == ServerActivation.Result.HANDLED || player.isMicrophoneMuted() || player.isVoiceDisabled()) return;
        var id = player.getInstance().getUuid();
        var link = links.get(id);
        if (link != null && link.service.getMuteManager().getMute(id).isEmpty()
                && link.capture(event.getPacket().getData(), event.getPacket().isStereo()))
            event.setResult(ServerActivation.Result.HANDLED);
    }

    private static boolean active(PlasmoVoiceServer api, UUID id) {
        return api.getUdpConnectionManager().getConnectionByPlayerId(id)
                .filter(connection -> connection.isConnected() && !connection.getPlayer().isVoiceDisabled()).isPresent();
    }

    @Override public boolean canConnect(UUID id) {
        var current = server;
        return current != null && active(current, id);
    }

    @Override public synchronized Link attach(UUID id) {
        var current = server;
        if (current == null || !active(current, id)) return null;
        var receiver = current.getPlayerManager().getPlayerById(id).orElse(null);
        var line = current.getSourceLineManager().getLineByName(VoiceSourceLine.PROXIMITY_NAME).orElse(null);
        if (receiver == null || line == null) return null;
        var link = new PlasmoLink(id, current, line, receiver);
        links.put(id, link);
        link.start();
        return link;
    }

    @Override public synchronized void onAddonShutdown() {
        var current = server;
        server = null;
        links.values().forEach(Link::close);
        if (current != null) current.getEventBus().unregister(this);
    }

    @Override public void close() {
        PlasmoVoiceServer.getAddonsLoader().unload(this);
        onAddonShutdown();
    }

    private final class PlasmoLink extends Link {
        private final PlasmoVoiceServer service;
        private final ServerSourceLine sourceLine;
        private final VoicePlayer receiver;
        private final LinkedHashMap<StreamKey, PlaybackStream<ServerDirectSource, AudioEncoder>> streams = new LinkedHashMap<>(16, .75f, true);
        private AudioDecoder mono;
        private AudioDecoder stereo;

        PlasmoLink(UUID id, PlasmoVoiceServer service, ServerSourceLine sourceLine, VoicePlayer receiver) {
            super(id, PlasmoMultimedia.this.router, Provider.PLASMO_VOICE);
            this.service = service;
            this.sourceLine = sourceLine;
            this.receiver = receiver;
        }

        @Override short[] decode(byte[] audio, boolean useStereo) throws Exception {
            if (!active(service, id) || receiver.isMicrophoneMuted() || service.getMuteManager().getMute(id).isPresent()) return null;
            var decoder = useStereo ? stereo : mono;
            if (decoder == null) {
                decoder = service.createOpusDecoder(useStereo);
                if (useStereo) stereo = decoder;
                else mono = decoder;
            }
            if (!decoder.isOpen()) decoder.open();
            var encryption = service.getDefaultEncryption();
            return decoder.decode(encryption == null ? audio : encryption.decrypt(audio));
        }

        @Override void send(MultimediaRouter.Delivery delivery, short[] samples) throws Exception {
            if (!active(service, id)) return;
            var publication = delivery.publication();
            var key = new StreamKey(delivery);
            var stream = streams.get(key);
            if (stream == null) {
                if (streams.size() >= 32) closeStream(streams.pollFirstEntry().getValue());
                var encoder = service.createOpusEncoder(false);
                ServerDirectSource source;
                try {
                    encoder.open();
                    source = sourceLine.createDirectSource(receiver, false);
                } catch (Exception failure) {
                    encoder.close();
                    throw failure;
                }
                if (publication.player() != null)
                    service.getPlayerManager().getPlayerById(publication.player()).ifPresent(source::setSender);
                stream = new PlaybackStream<>(source, encoder);
                streams.put(key, stream);
            }
            var encoding = stream.encoder.encode(samples);
            var encryption = service.getDefaultEncryption();
            if (router.canDeliver(id, this, delivery))
                stream.channel.sendAudioFrame(encryption == null ? encoding : encryption.encrypt(encoding), stream.nextSequence());
        }

        @Override void release() {
            if (mono != null) mono.close();
            if (stereo != null) stereo.close();
            streams.values().forEach(PlasmoLink::closeStream);
        }

        private static void closeStream(PlaybackStream<ServerDirectSource, AudioEncoder> stream) {
            try { stream.channel.remove(); }
            finally { stream.encoder.close(); }
        }
        @Override void detach() { links.remove(id, this); }
    }
}
