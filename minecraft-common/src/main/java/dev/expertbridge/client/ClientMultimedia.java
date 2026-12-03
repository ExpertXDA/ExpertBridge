package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaClientLink;
import dev.expertbridge.core.MultimediaControl;
import java.net.InetAddress;
import java.util.EnumMap;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import net.minecraft.client.Minecraft;

/** Client grants and device lifecycle survive only the current authenticated game session. */
final class ClientMultimedia {
    private static final AudioFormat PCM = new AudioFormat(16_000, 16, 1, true, false);
    private static final EnumMap<Medium, Lane> LANES = new EnumMap<>(Medium.class);
    private static long epoch;
    private static boolean keyDown;
    private static volatile boolean microphone;
    private static volatile boolean listen = true;
    private static volatile boolean share;
    private static volatile String audioError;
    private static volatile Ear ears;
    private static int availableProviders;
    private static Provider activeProvider;

    private static final class Lane {
        final MultimediaClientLink link;
        final AtomicLong sequence = new AtomicLong();
        volatile boolean alive = true;
        volatile UUID talkChannel;
        volatile boolean recording;

        Lane(MultimediaControl.Endpoint endpoint, InetAddress host) {
            link = new MultimediaClientLink(endpoint, host, this::receive, () -> {
                var client = Minecraft.getInstance();
                client.execute(() -> {
                    if (LANES.remove(endpoint.medium(), this)) stop();
                });
            });
        }

        void receive(MultimediaClientLink.Output output) {
            if (!alive) return;
            if (output.frame().format() == Format.PCM_16K_MONO) {
                var playback = ears;
                if (listen && playback != null) playback.offer(new Heard(this, output));
            } else {
                ClientMultimediaVideo.offer(link, output);
            }
        }

        void stop() {
            alive = false;
            talkChannel = null;
            link.clearOutgoing();
            Thread.startVirtualThread(link::close);
        }

        UUID publisher() {
            var channels = link.channels().stream().filter(channel -> link.access(channel).publish()).limit(2).toList();
            return channels.size() == 1 ? channels.getFirst() : null;
        }

        void capture(UUID channel) {
            talkChannel = channel;
            if (recording) return;
            recording = true;
            Thread.startVirtualThread(() -> {
                try {
                    if (!alive || !microphone || !channel.equals(talkChannel)) return;
                    try (var input = AudioSystem.getTargetDataLine(PCM)) {
                        input.open(PCM, 640 * 4);
                        input.start();
                        while (alive && microphone && channel.equals(talkChannel) && link.access(channel).publish()) {
                            byte[] data = new byte[640];
                            if (input.read(data, 0, data.length) == data.length && alive && microphone && channel.equals(talkChannel))
                                link.publish(channel, new Frame(Format.PCM_16K_MONO, sequence.getAndIncrement(), data), share);
                        }
                    }
                } catch (LineUnavailableException | IllegalArgumentException | SecurityException failure) {
                    audioError = failure.getClass().getSimpleName();
                } finally {
                    recording = false;
                }
            });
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
                        if (first == null) first = queue.pollFirst(100, TimeUnit.MILLISECONDS);
                        if (first == null) continue;
                        var mix = new int[640];
                        var sources = new java.util.HashSet<UUID>();
                        var currentVolumes = volumes;
                        add(first, mix, sources, currentVolumes);
                        Heard next;
                        while ((next = queue.peekFirst()) != null && !sources.contains(next.output().source())) {
                            var heard = queue.pollFirst();
                            if (heard != null) add(heard, mix, sources, currentVolumes);
                        }
                        var samples = new short[640];
                        for (int i = 0; i < mix.length; i++)
                            samples[i] = (short) Math.clamp(mix[i], Short.MIN_VALUE, Short.MAX_VALUE);
                        if (running && listen) line.submit(samples);
                        first = null;
                    }
                }
            } catch (RuntimeException failure) {
                audioError = failure.getClass().getSimpleName();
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
            float left = output.gain() * volumes.forCategory(output.category()), right = left;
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
            byte[] pcm = output.frame().payload();
            for (int i = 0; i < pcm.length; i += 2) {
                short sample = (short) ((pcm[i] & 255) | pcm[i + 1] << 8);
                mix[i] += Math.round(left * sample);
                mix[i + 1] += Math.round(right * sample);
            }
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
    }
    static void cyclePreference() {
        var current = preferred();
        var next = current == null ? Provider.NATIVE : switch (current) {
            case NATIVE -> Provider.SIMPLE_VOICE_CHAT;
            case SIMPLE_VOICE_CHAT -> Provider.PLASMO_VOICE;
            case PLASMO_VOICE -> null;
        };
        ClientUiPreferences.set("multimedia.audio-provider", next == null ? "AUTO" : next.name());
        ClientBridge.sendMultimediaPreference();
    }
    static boolean connected(Medium medium) {
        var lane = LANES.get(medium);
        return lane != null && lane.link.connected();
    }

    static MultimediaClientLink video() {
        var lane = LANES.get(Medium.VIDEO);
        return lane == null ? null : lane.link;
    }

    static void endpoint(MultimediaControl.Endpoint message, InetAddress host) {
        if (message.epoch() != epoch || host == null || LANES.containsKey(message.medium())) return;
        var lane = new Lane(message, host);
        LANES.put(message.medium(), lane);
        if (message.medium() == Medium.AUDIO) lane.link.controls(!microphone, !listen);
        lane.link.start();
    }

    static void stop(MultimediaControl.Stop message) {
        if (message.epoch() != epoch) return;
        var lane = LANES.remove(message.medium());
        if (lane != null) lane.stop();
    }

    static void reset() {
        epoch = 0;
        microphone = false;
        listen = true;
        share = false;
        keyDown = false;
        audioError = null;
        availableProviders = 0;
        activeProvider = null;
        LANES.values().forEach(Lane::stop);
        LANES.clear();
        stopPlayback();
        ClientMultimediaVideo.reset();
    }

    static void tick(Minecraft client) {
        if (epoch == 0) return;
        if (LANES.isEmpty()) {
            if (ears != null) stopPlayback();
            if (ClientMultimediaVideo.sharing() || ClientMultimediaVideo.videoWidth() != 0)
                ClientMultimediaVideo.tick(client, null);
            return;
        }
        if (client.player != null) {
            double yaw = Math.toRadians(client.player.getYRot());
            LISTENER.set(new Listener(client.player.getX(), client.player.getZ(), -Math.cos(yaw), -Math.sin(yaw)));
        }
        var audio = LANES.get(Medium.AUDIO);
        boolean pressed = client.isWindowActive() && client.screen == null && client.getOverlay() == null
                && BridgeKeyControls.talkMapping().isDown();
        if (audio != null && !pressed && audio.talkChannel != null) {
            audio.talkChannel = null;
            audio.link.clearOutgoing();
        }
        if (audio != null && pressed && !keyDown && microphone && !audio.recording) {
            var channel = audio.publisher();
            if (channel != null) audio.capture(channel);
        }
        keyDown = pressed;
        String device = client.options.soundDevice().get();
        var volumes = new Volumes(client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.VOICE),
                client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.RECORDS),
                client.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.BLOCKS));
        var playback = ears;
        if (playback != null && (!playback.device.equals(device) || audio == null || !listen)) stopPlayback();
        if (listen && audio != null && audio.link.connected() && !audio.link.channels().isEmpty()
                && ears == null && audioError == null) {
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
    static boolean share() { return share; }
    static String error() { return audioError; }
    static void microphone(boolean value) {
        microphone = value;
        var lane = LANES.get(Medium.AUDIO);
        if (!value && lane != null) {
            lane.talkChannel = null;
            lane.link.clearOutgoing();
        }
        updateControls();
    }
    static void listen(boolean value) {
        listen = value;
        if (!value) stopPlayback();
        updateControls();
    }
    static void share(boolean value) {
        share = value;
        var lane = LANES.get(Medium.AUDIO);
        if (!value && lane != null) lane.link.clearOutgoing();
    }
    private static void updateControls() {
        audioError = null;
        var lane = LANES.get(Medium.AUDIO);
        if (lane != null) lane.link.controls(!microphone, !listen);
    }
}
