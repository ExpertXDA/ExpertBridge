package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaRouter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.audio.codec.AudioDecoder;
import su.plo.voice.api.audio.codec.AudioEncoder;
import su.plo.voice.api.event.EventPriority;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.capture.ServerActivation;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.source.BaseServerDirectSource;
import su.plo.voice.api.server.audio.source.ServerAudioSource;
import su.plo.voice.api.server.audio.source.ServerDirectSource;
import su.plo.voice.api.server.audio.source.ServerPlayerSource;
import su.plo.voice.api.server.event.audio.capture.PlayerServerActivationEvent;
import su.plo.voice.api.server.event.audio.source.ServerSourceCreatedEvent;
import su.plo.voice.api.server.player.VoicePlayer;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;

@Addon(id = "expertbridge", name = "ExpertBridge", version = "4.0", authors = {"ExpertX_DA"})
final class PlasmoMultimedia implements ExternalMultimedia, AddonInitializer {
    private static final String SPECTATOR_ADDON = "pv-addon-spectator";
    private final MultimediaRouter router;
    private final Logger logger;
    private final Map<UUID, PlasmoLink> links = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> bridgeSources = ConcurrentHashMap.newKeySet();
    @InjectPlasmoVoice private PlasmoVoiceServer injected;
    private volatile PlasmoVoiceServer server;
    private Object suppressedSpectator;

    static ExternalMultimedia register(BridgePlugin plugin, MultimediaRouter router) {
        var integration = new PlasmoMultimedia(router, plugin.getLogger());
        PlasmoVoiceServer.getAddonsLoader().load(integration);
        return integration;
    }

    private PlasmoMultimedia(MultimediaRouter router, Logger logger) {
        this.router = router;
        this.logger = logger;
    }
    @Override public Provider provider() { return Provider.PLASMO_VOICE; }

    @Override public void onAddonInitialize() {
        server = injected;
        server.getEventBus().register(this, PlayerServerActivationEvent.class, EventPriority.LOWEST, this::microphone);
        server.getEventBus().register(this, ServerSourceCreatedEvent.class, EventPriority.LOWEST,
                event -> protectSource(event.getSource()));
        for (var line : server.getSourceLineManager().getLines()) line.getSources().forEach(this::protectSource);
        suppressSpectatorRouting();
    }

    @Override public void tick(long now) { suppressSpectatorRouting(); }

    private synchronized void suppressSpectatorRouting() {
        var current = server;
        if (current == null) return;
        // This add-on rebroadcasts spectator PCM through anonymous static sources.
        // Reinstall its listener on detach so Bridge only owns the policy while active.
        var addon = current.getAddonManager().getAddon(SPECTATOR_ADDON).flatMap(container -> container.getInstance());
        if (addon.isEmpty() || addon.get() == suppressedSpectator) return;
        current.getEventBus().unregister(addon.get());
        suppressedSpectator = addon.get();
        logger.warning("Plasmo Voice spectator rebroadcast suspended: ExpertBridge applies directional voice privacy.");
    }

    private void protectSource(ServerAudioSource<?> source) {
        if (source instanceof ServerPlayerSource player) {
            UUID id = player.getPlayer().getInstance().getUuid();
            source.<VoicePlayer>addFilter(listener -> {
                UUID receiver = listener.getInstance().getUuid();
                return server == null || !links.containsKey(receiver) && !managedCall(id)
                        && router.voiceAudienceAllows(id, receiver);
            });
        } else if (source instanceof BaseServerDirectSource direct) {
            source.<VoicePlayer>addFilter(listener -> {
                var sender = direct.getSender();
                UUID receiver = listener.getInstance().getUuid();
                return server == null || sender == null
                        || router.voiceAudienceAllows(sender.getInstance().getUuid(), receiver)
                        && (bridgeSources.contains(source.getId()) || !managedCall(receiver) && !managedCall(sender.getInstance().getUuid()));
            });
        }
    }

    private boolean managedCall(UUID player) {
        var link = links.get(player);
        return link != null && router.inManagedVoiceCall(player, link);
    }

    private void microphone(PlayerServerActivationEvent event) {
        var player = event.getPlayer();
        if (event.getResult() == ServerActivation.Result.HANDLED) return;
        var id = player.getInstance().getUuid();
        var link = links.get(id);
        if (!PlasmoWire.ACTIVATION.equals(event.getActivation().getId())) {
            if (managedCall(id)) event.setResult(ServerActivation.Result.HANDLED);
            return;
        }
        if (player.isMicrophoneMuted() || player.isVoiceDisabled()) return;
        if (link != null && link.service.getMuteManager().getMute(id).isEmpty()) {
            boolean captured = link.capture(event.getPacket().getData(), event.getPacket().isStereo());
            if (captured || router.inManagedVoiceCall(id, link)) event.setResult(ServerActivation.Result.HANDLED);
        }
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
        if (current != null) {
            current.getEventBus().unregister(this);
            Object spectator = suppressedSpectator;
            suppressedSpectator = null;
            if (spectator != null && current.getAddonManager().getAddon(spectator).isPresent()) {
                current.getEventBus().register(spectator, spectator);
            }
        }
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
                    bridgeSources.add(source.getId());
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
            streams.values().forEach(this::closeStream);
        }

        private void closeStream(PlaybackStream<ServerDirectSource, AudioEncoder> stream) {
            try { stream.channel.remove(); }
            finally {
                bridgeSources.remove(stream.channel.getId());
                stream.encoder.close();
            }
        }
        @Override void detach() { links.remove(id, this); }
    }
}
