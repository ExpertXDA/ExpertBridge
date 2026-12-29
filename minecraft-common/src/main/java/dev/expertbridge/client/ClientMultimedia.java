package dev.expertbridge.client;

import com.mojang.logging.LogUtils;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaClientLink;
import dev.expertbridge.core.VoicePcm;
import dev.expertbridge.core.MultimediaControl;
import java.net.InetAddress;
import java.util.EnumMap;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;

/** Client grants and device lifecycle survive only the current authenticated game session. */
final class ClientMultimedia {
    private static final EnumMap<Medium, Lane> LANES = new EnumMap<>(Medium.class);
    private static final EnumMap<Medium, MultimediaClientLink.Diagnostics> CLOSED_LINKS = new EnumMap<>(Medium.class);
    private static long epoch;
    private static volatile boolean microphone;
    private static volatile boolean listen = true;
    private static volatile String playbackError;
    private static String playbackDevice;
    private static volatile String microphoneError;
    private static volatile boolean processingFailed;
    private static final long PROVIDER_SWITCH_GRACE_NANOS = 4_000_000_000L;
    private static final AtomicReference<VoiceProcessing> CAPTURE_PROCESSING = new AtomicReference<>();
    private static final ExternalVoiceCapture EXTERNAL_CAPTURE = new ExternalVoiceCapture();
    private static volatile Lane captureOwner;
    private static final AtomicReference<VoiceNoteCapture.LiveInput> NOTE_INPUT = new AtomicReference<>();

    static VoiceNoteCapture.LiveInput tapMicrophone() {
        var owner = captureOwner;
        if (owner == null) return null;
        synchronized (owner) {
            if (owner.openedInput == null || owner.talkChannel == null) return null;
            var input = new VoiceNoteCapture.LiveInput(owner, owner.openedInput.rate());
            return NOTE_INPUT.compareAndSet(null, input) ? input : null;
        }
    }

    static void releaseNoteInput(VoiceNoteCapture.LiveInput input) {
        NOTE_INPUT.compareAndSet(input, null);
    }
    private static long providerSwitchDeadline;
    private static VoiceInput.Settings inputSettings;
    private static volatile Ear ears;
    private static int availableProviders;
    private static Provider activeProvider;

    private static final class Lane {
        final MultimediaClientLink link;
        final AtomicLong sequence = new AtomicLong();
        volatile boolean alive = true;
        volatile UUID talkChannel;
        private boolean recording;
        private long captureGeneration;
        private VoiceInput openedInput;

        Lane(MultimediaControl.Endpoint endpoint, InetAddress host) {
            link = new MultimediaClientLink(endpoint, host, this::receive,
                    () -> Minecraft.getInstance().execute(() -> linkEnded(endpoint.medium(), this)),
                    this::revokeVideoSource, endpoint.medium() == Medium.VIDEO && LiveVideoCodec.available());
        }

        void revokeVideoSource(UUID channel, UUID source) {
            if (alive) ClientMultimediaVideo.VIEWS.revoke(link, channel, source);
        }

        void receive(MultimediaClientLink.Output output) {
            if (!alive) return;
            if (output.frame().format().medium() == Medium.AUDIO) {
                var playback = ears;
                if (listen && playback != null) playback.offer(new Heard(this, output));
            } else {
                ClientMultimediaVideo.offer(link, output);
            }
        }

        void stop() {
            alive = false;
            stopCapture();
            Thread.startVirtualThread(link::close);
        }

        UUID publisher() {
            var channels = link.channels().stream().filter(channel -> link.access(channel).publish()).limit(2).toList();
            return channels.size() == 1 ? channels.getFirst() : null;
        }

        private synchronized void capture(UUID channel, VoiceInput.Settings settings) {
            if (recording || captureOwner != null) return;
            captureOwner = this;
            talkChannel = channel;
            recording = true;
            long generation = ++captureGeneration;
            Thread.startVirtualThread(() -> record(channel, settings, generation));
        }

        private synchronized boolean capturing(UUID channel, long generation) {
            return alive && microphone && generation == captureGeneration && channel.equals(talkChannel)
                    && link.access(channel).publish();
        }

        private void record(UUID channel, VoiceInput.Settings settings, long generation) {
            VoiceProcessing processing = null;
            try {
                if (!capturing(channel, generation)) return;
                try (var input = VoiceInput.open(settings.device())) {
                    synchronized (this) {
                        if (!capturing(channel, generation)) return;
                        openedInput = input;
                    }
                    Format voiceFormat = link.preferredAudioFormat(channel);
                    int rate = voiceFormat == Format.PCM_48K_MONO ? 48_000 : 16_000;
                    if (settings.processing().enabled()) {
                        try {
                            processing = new VoiceProcessing(settings.processing(), rate);
                            synchronized (this) {
                                if (!capturing(channel, generation)) return;
                                processingFailed = false;
                                CAPTURE_PROCESSING.set(processing);
                            }
                        } catch (RuntimeException | LinkageError failure) {
                            processingFailure(channel, generation, failure);
                        }
                    }
                    var gate = new VoiceInput.Gate();
                    while (capturing(channel, generation)) {
                        byte[] raw = input.nextRaw();
                        if (raw == null) {
                            if (capturing(channel, generation)) throw new IllegalStateException("Microphone stopped");
                            break;
                        }
                        var note = NOTE_INPUT.get();
                        if (note != null) note.offer(this, raw);
                        byte[] data = raw.length == voiceFormat.limit() ? raw : VoiceInput.normalize(raw, 1, rate / 50);
                        if (processing != null) {
                            try {
                                processing.process(data);
                            } catch (RuntimeException | LinkageError failure) {
                                processingFailure(channel, generation, failure);
                                releaseProcessing(processing);
                                processing = null;
                            }
                        }
                        if (settings.activation() && !gate.audible(VoiceInput.level(data), settings.threshold())) continue;
                        VoiceInput.amplifyWithHeadroom(data, settings.gain());
                        synchronized (this) {
                            if (capturing(channel, generation))
                                link.publish(channel, new Frame(voiceFormat, sequence.getAndIncrement(), data), true);
                        }
                    }
                }
            } catch (javax.sound.sampled.LineUnavailableException | RuntimeException failure) {
                synchronized (this) {
                    if (capturing(channel, generation)) microphoneError = failure.getClass().getSimpleName();
                }
            } finally {
                try {
                    if (processing != null) releaseProcessing(processing);
                } finally {
                    synchronized (this) {
                        openedInput = null;
                        var note = NOTE_INPUT.get();
                        if (note != null) note.sourceClosed(this);
                        recording = false;
                        if (generation == captureGeneration) talkChannel = null;
                    }
                    Minecraft.getInstance().execute(() -> {
                        if (captureOwner == this) captureOwner = null;
                    });
                }
            }
        }

        private synchronized void processingFailure(UUID channel, long generation, Throwable failure) {
            if (capturing(channel, generation) && !processingFailed) {
                processingFailed = true;
                LogUtils.getLogger().warn("ExpertBridge voice processing is unavailable; using unfiltered microphone audio", failure);
            }
        }

        private static void releaseProcessing(VoiceProcessing processing) {
            CAPTURE_PROCESSING.compareAndSet(processing, null);
            processing.close();
        }

        private synchronized void stopCapture() {
            if (talkChannel == null) return;
            talkChannel = null;
            captureGeneration++;
            link.clearOutgoing();
            var input = openedInput;
            if (input != null) Thread.startVirtualThread(input::close);
        }
    }

    private record Heard(Lane lane, MultimediaClientLink.Output output) { }
    private record Listener(double x, double z, double rightX, double rightZ) { }
    private record Volumes(float speech, float music, float effects) {
        float forCategory(dev.expertbridge.api.Multimedia.Category category) {
            return switch (category) {
                case SPEECH -> speech;
                case MUSIC -> music;
                case EFFECT, PRESENTATION -> effects;
            };
        }
    }
    private static final AtomicReference<Listener> LISTENER = new AtomicReference<>(new Listener(0, 0, 1, 0));

    private static final class Ear {
        private static final int RATE = 48_000;
        private static final int STEREO_FRAME = RATE / 25;
        private static final short[] SILENCE = new short[STEREO_FRAME];
        final LinkedBlockingDeque<Heard> queue = new LinkedBlockingDeque<>(32);
        final Thread worker;
        final String device;
        volatile boolean running = true;
        volatile Volumes volumes;

        Ear(String device, Volumes volumes) {
            this.device = device;
            this.volumes = volumes;
            worker = Thread.ofPlatform().daemon().name("ExpertBridge audio playback").unstarted(this::play);
        }

        void offer(Heard heard) {
            if (!queue.offerLast(heard)) {
                queue.pollFirst();
                queue.offerLast(heard);
            }
        }

        void play() {
            try {
                Heard first = queue.pollFirst(5, TimeUnit.SECONDS);
                if (first == null || !running || !listen) return;
                try (var line = new MultimediaPlayback(device)) {
                    while (running && listen) {
                        var activeProcessing = CAPTURE_PROCESSING.get();
                        boolean echoReference = activeProcessing != null && activeProcessing.needsReference();
                        if (first == null) first = echoReference ? queue.pollFirst() : queue.pollFirst(100, TimeUnit.MILLISECONDS);
                        if (first == null && !echoReference) continue;
                        // Keep the playback clock advancing through network gaps while AEC consumes the reference.
                        short[] samples = SILENCE;
                        if (first != null) {
                            var mix = new int[STEREO_FRAME];
                            var sources = new java.util.HashSet<UUID>();
                            var currentVolumes = volumes;
                            add(first, mix, sources, currentVolumes);
                            Heard next;
                            while ((next = queue.peekFirst()) != null && !sources.contains(next.output().source())) {
                                var heard = queue.pollFirst();
                                if (heard != null) add(heard, mix, sources, currentVolumes);
                            }
                            int peak = Short.MAX_VALUE;
                            for (int value : mix) peak = Math.max(peak, Math.abs(value));
                            float gain = (float) Short.MAX_VALUE / peak;
                            samples = new short[STEREO_FRAME];
                            for (int i = 0; i < mix.length; i++) samples[i] = (short) Math.round(mix[i] * gain);
                        }
                        if (running && listen) {
                            line.submit(samples, RATE);
                            var processing = CAPTURE_PROCESSING.get();
                            if (processing != null && processing.needsReference()) {
                                processing.played(samples, line.queuedDelayBeforeLastFrame());
                            }
                        }
                        first = null;
                    }
                }
            } catch (RuntimeException failure) {
                if (ears == this && running) playbackError = failure.getClass().getSimpleName();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                running = false;
            }
        }

        private static void add(Heard heard, int[] mix, java.util.Set<UUID> sources, Volumes volumes) {
            if (!heard.lane().alive || !heard.lane().link.access(heard.output().channel()).receive()) return;
            var output = heard.output();
            sources.add(output.source());
            boolean speech = output.category() == Category.SPEECH;
            float volume = volumes.forCategory(output.category());
            if (speech) volume *= ClientVoiceMix.volume(output.source()) / 100f;
            float left = output.gain() * volume, right = left;
            var position = output.position();
            if (position != null) {
                var listener = LISTENER.get();
                double dx = position.x() - listener.x(), dz = position.z() - listener.z();
                double length = Math.hypot(dx, dz);
                if (length > 0) {
                    double pan = Math.clamp((dx * listener.rightX() + dz * listener.rightZ()) / length, -1.0, 1.0);
                    left *= (float) Math.sqrt((1 - pan) / 2);
                    right *= (float) Math.sqrt((1 + pan) / 2);
                }
            }
            short[] pcm = VoicePcm.decode48k(output.frame(), 1);
            long energy = 0;
            for (int i = 0; i < pcm.length; i++) {
                int sample = pcm[i];
                mix[i * 2] += Math.round(left * sample);
                mix[i * 2 + 1] += Math.round(right * sample);
                if (speech) energy += (long) sample * sample;
            }
            if (speech) ClientVoiceMix.heard(output.channel(), output.source(), energy, pcm.length);
        }
    }

    private ClientMultimedia() { }

    static void hello(long current) {
        if (epoch != current) reset();
        epoch = current;
    }

    static boolean available() { return epoch != 0; }
    static Provider preferred() {
        try { return Provider.valueOf(ClientUiPreferences.get("multimedia.audio-provider", "AUTO")); }
        catch (IllegalArgumentException unknown) { return null; }
    }
    static Provider activeProvider() { return activeProvider; }
    static boolean providerAvailable(Provider provider) { return (availableProviders & 1 << provider.ordinal()) != 0; }
    static void audioStatus(MultimediaControl.AudioStatus status) {
        if (status.epoch() != epoch) return;
        availableProviders = status.availableMask();
        activeProvider = status.active();
        if (activeProvider != null && (preferred() == null || preferred() == activeProvider))
            providerSwitchDeadline = 0;
    }
    static void cyclePreference() {
        var current = preferred();
        var next = current == null ? Provider.NATIVE : switch (current) {
            case NATIVE -> Provider.SIMPLE_VOICE_CHAT;
            case SIMPLE_VOICE_CHAT -> Provider.PLASMO_VOICE;
            case PLASMO_VOICE -> null;
        };
        ClientUiPreferences.set("multimedia.audio-provider", next == null ? "AUTO" : next.name());
        if (activeProvider != null) providerSwitchDeadline = System.nanoTime() + PROVIDER_SWITCH_GRACE_NANOS;
        ClientBridge.sendMultimediaPreference();
    }
    static boolean connected(Medium medium) {
        var lane = LANES.get(medium);
        return lane != null && lane.link.connected();
    }

    static MultimediaClientLink.Diagnostics diagnostics(Medium medium) {
        var lane = LANES.get(medium);
        return lane == null ? CLOSED_LINKS.get(medium) : lane.link.diagnostics();
    }

    static boolean microphoneFailed() { return microphoneError != null; }
    static boolean playbackFailed() { return playbackError != null; }

    static MultimediaClientLink video() {
        var lane = LANES.get(Medium.VIDEO);
        return lane == null ? null : lane.link;
    }

    private static void linkEnded(Medium medium, Lane lane) {
        if (LANES.remove(medium, lane)) {
            CLOSED_LINKS.put(medium, lane.link.diagnostics());
            lane.stop();
        }
    }

    static void endpoint(MultimediaControl.Endpoint message, InetAddress host) {
        if (message.epoch() != epoch || host == null || LANES.containsKey(message.medium())) return;
        var lane = new Lane(message, host);
        LANES.put(message.medium(), lane);
        CLOSED_LINKS.remove(message.medium());
        if (message.medium() == Medium.AUDIO) lane.link.controls(!microphone, !listen);
        lane.link.start();
    }

    static void stop(MultimediaControl.Stop message) {
        if (message.epoch() != epoch) return;
        CLOSED_LINKS.remove(message.medium());
        var lane = LANES.remove(message.medium());
        if (lane != null) lane.stop();
    }

    static void reset() {
        epoch = 0;
        microphone = false;
        listen = true;
        microphoneError = null;
        processingFailed = false;
        playbackError = null;
        playbackDevice = null;
        availableProviders = 0;
        activeProvider = null;
        providerSwitchDeadline = 0;
        LANES.values().forEach(Lane::stop);
        LANES.clear();
        CLOSED_LINKS.clear();
        stopPlayback();
        ClientMultimediaVideo.reset();
    }

    static void tick(Minecraft client) {
        var audio = LANES.get(Medium.AUDIO);
        UUID publisher = epoch != 0 && microphone && microphoneError == null && activeProvider == Provider.NATIVE
                && audio != null && audio.link.connected() ? audio.publisher() : null;
        // A native route can disconnect the previous endpoint before its TLS session is ready.
        boolean changingProvider = providerSwitchDeadline != 0 && System.nanoTime() - providerSwitchDeadline < 0;
        boolean captureReady = (activeProvider != null || !changingProvider)
                && EXTERNAL_CAPTURE.select(activeProvider, captureOwner == null);
        if (epoch == 0) return;
        if (LANES.isEmpty()) {
            if (ears != null) stopPlayback();
            if (ClientMultimediaVideo.sharing() || ClientMultimediaVideo.VIEWS.hasFrames())
                ClientMultimediaVideo.tick(client, null);
            return;
        }
        if (client.player != null) {
            double yaw = Math.toRadians(client.player.getYRot());
            LISTENER.set(new Listener(client.player.getX(), client.player.getZ(), -Math.cos(yaw), -Math.sin(yaw)));
        }
        if (audio != null) {
            var settings = inputSettings();
            boolean voiceScreen = client.screen == null
                    || client.screen instanceof BridgeMultimediaScreen screen && screen.watchingVideo()
                    || client.screen instanceof RemoteUiScreen remote
                        && (remote.allowsVoiceForCall(publisher) || remote.allowsVoiceForLiveVideo(video()));
            // Keep an already authorized microphone open through the resource pack fade.
            // A loading screen must never start a new capture or switch rooms.
            boolean continuing = publisher != null && publisher.equals(audio.talkChannel)
                    && client.player != null && client.level != null
                    && client.getOverlay() instanceof net.minecraft.client.gui.screens.LoadingOverlay;
            boolean listeningForSpeech = publisher != null && captureReady
                    && client.isWindowActive() && (client.getOverlay() == null || continuing) && voiceScreen
                    && (settings.activation() || BridgeKeyControls.talking(client));
            UUID wanted = listeningForSpeech ? publisher : null;
            if (!Objects.equals(audio.talkChannel, wanted)) {
                audio.stopCapture();
                if (wanted != null) audio.capture(wanted, settings);
            }
        }
        String device = client.options.soundDevice().get();
        if (!Objects.equals(playbackDevice, device)) {
            playbackDevice = device;
            playbackError = null;
            stopPlayback();
        }
        var volumes = new Volumes(client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.VOICE),
                client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.RECORDS),
                client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.BLOCKS));
        var playback = ears;
        if (playback != null && (audio == null || !listen)) stopPlayback();
        if (listen && audio != null && audio.link.connected() && !audio.link.channels().isEmpty()
                && ears == null && playbackError == null) {
            ClientVoiceMix.load();
            var started = new Ear(device, volumes);
            ears = started;
            started.worker.start();
        }
        playback = ears;
        if (playback != null) {
            playback.volumes = volumes;
            if (!playback.running) ears = null;
        }
        ClientMultimediaVideo.tick(client, LANES.get(Medium.VIDEO) == null ? null : LANES.get(Medium.VIDEO).link);
    }

    private static void stopPlayback() {
        ClientVoiceMix.clear();
        var playback = ears;
        if (playback != null) {
            playback.running = false;
            playback.queue.clear();
            playback.worker.interrupt();
            ears = null;
        }
    }

    static boolean microphone() { return microphone; }
    static boolean listen() { return listen; }

    static boolean receivesVoice(UUID channel) {
        var lane = LANES.get(Medium.AUDIO);
        return listen && activeProvider == Provider.NATIVE && lane != null && lane.link.connected()
                && lane.link.access(channel).receive();
    }
    static boolean shareAvailable() {
        var lane = LANES.get(Medium.AUDIO);
        return lane != null && activeProvider == Provider.NATIVE && lane.publisher() != null;
    }
    static boolean share() {
        var lane = LANES.get(Medium.AUDIO);
        return lane != null && lane.link.sharesMicrophone(lane.publisher());
    }
    static String error() { return microphoneError == null ? playbackError : microphoneError; }
    static boolean processingFailed() { return processingFailed; }

    static VoiceInput.Settings inputSettings() {
        if (inputSettings == null) inputSettings = VoiceInput.Settings.read();
        return inputSettings;
    }

    static void inputSettings(VoiceInput.Settings value) {
        if (value.equals(inputSettings())) return;
        inputSettings = value;
        value.save();
        microphoneError = null;
        processingFailed = false;
        var lane = LANES.get(Medium.AUDIO);
        if (lane != null) lane.stopCapture();
    }

    static void microphone(boolean value) {
        microphone = value;
        var lane = LANES.get(Medium.AUDIO);
        if (!value && lane != null) lane.stopCapture();
        microphoneError = null;
        updateControls();
    }
    static void listen(boolean value) {
        listen = value;
        if (!value) stopPlayback();
        playbackError = null;
        updateControls();
    }
    static void share(boolean value) {
        var lane = LANES.get(Medium.AUDIO);
        if (lane != null) lane.link.shareMicrophone(value && activeProvider == Provider.NATIVE ? lane.publisher() : null);
    }
    private static void updateControls() {
        var lane = LANES.get(Medium.AUDIO);
        if (lane != null) lane.link.controls(!microphone, !listen);
    }
}
