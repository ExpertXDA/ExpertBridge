package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaRouter;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicBoolean;

interface ExternalMultimedia extends AutoCloseable {
    Provider provider();
    Link attach(UUID id);
    boolean canConnect(UUID id);
    default void playerGone(UUID id) { }
    default void tick(long now) { }
    default String transportStatus() { return "external"; }
    @Override void close();

    record StreamKey(UUID channel, UUID source) {
        StreamKey(MultimediaRouter.Delivery delivery) {
            this(delivery.channel(), delivery.publication().source());
        }
    }

    /** Numbers frames for one receiver and room independently of the sender's current connection. */
    final class PlaybackStream<C, E> {
        final C channel;
        final E encoder;
        private long sequence;

        PlaybackStream(C channel, E encoder) {
            this.channel = channel;
            this.encoder = encoder;
        }

        long nextSequence() { return sequence++; }
    }

    /** A provider callback never waits for a decode, an encoder, or another provider's transport. */
    abstract class Link implements MultimediaRouter.Endpoint, AutoCloseable {
        private record Incoming(UUID channel, byte[] encoded, boolean stereo, long consent) { }
        final UUID id;
        final MultimediaRouter router;
        final Provider provider;
        private final LinkedBlockingDeque<Object> queue = new LinkedBlockingDeque<>(16);
        private final AtomicBoolean stopped = new AtomicBoolean();
        private Thread worker;
        private long sequence;

        Link(UUID id, MultimediaRouter router, Provider provider) {
            this.id = id;
            this.router = router;
            this.provider = provider;
        }

        final void start() { worker = Thread.startVirtualThread(this::run); }
        @Override public final Provider provider() { return provider; }
        @Override public final void grant(UUID channel, Access access, Format format) { }
        @Override public final void offer(MultimediaRouter.Delivery value) { enqueue(value); }
        final boolean capture(byte[] encoded, boolean stereo) {
            UUID channel = router.selectedAudioChannel(id, this);
            if (channel == null || stopped.get()) return false;
            if (encoded.length > 0 && encoded.length <= 2048) {
                long consent = router.externalVoiceToken(id, this, channel);
                enqueue(new Incoming(channel, encoded.clone(), stereo, consent));
            }
            return true;
        }

        private void enqueue(Object event) {
            if (stopped.get() || queue.offerLast(event)) return;
            queue.pollFirst();
            queue.offerLast(event);
        }

        private void run() {
            try {
                while (!stopped.get()) {
                    switch (queue.takeFirst()) {
                        case Incoming voice -> {
                            if (!voice.channel().equals(router.selectedAudioChannel(id, this))) continue;
                            try {
                                short[] decoded = decode(voice.encoded(), voice.stereo());
                                byte[] pcm = toPcm(decoded, voice.stereo() ? 2 : 1);
                                if (pcm != null && !stopped.get())
                                    router.publishExternalVoice(id, this, voice.channel(),
                                            new Frame(Format.PCM_16K_MONO, sequence++, pcm), voice.consent());
                            } catch (Exception ignored) { }
                        }
                        case MultimediaRouter.Delivery delivery -> {
                            if (!stopped.get() && router.canDeliver(id, this, delivery)) {
                                try { send(delivery, fromPcm(delivery.publication().frame().payload(), delivery.gain())); }
                                catch (Exception ignored) { }
                            }
                        }
                        default -> throw new IllegalStateException("Unknown media work");
                    }
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                release();
            }
        }

        abstract short[] decode(byte[] audio, boolean stereo) throws Exception;
        abstract void send(MultimediaRouter.Delivery delivery, short[] samples) throws Exception;
        abstract void release();
        abstract void detach();

        @Override public final void close() {
            if (!stopped.compareAndSet(false, true)) return;
            router.disconnect(id, Medium.AUDIO, this);
            detach();
            queue.clear();
            worker.interrupt();
        }
    }

    static byte[] toPcm(short[] audio, int stride) {
        if (audio == null || audio.length != 960 * stride) return null;
        byte[] pcm = new byte[640];
        for (int i = 0; i < 320; i++) {
            int sample = 0;
            for (int j = 0; j < 3 * stride; j++) sample += audio[i * 3 * stride + j];
            sample /= 3 * stride;
            pcm[i * 2] = (byte) sample;
            pcm[i * 2 + 1] = (byte) (sample >> 8);
        }
        return pcm;
    }

    static short[] fromPcm(byte[] pcm, float gain) {
        short[] result = new short[960];
        for (int i = 0; i < 320; i++) {
            short sample = (short) ((pcm[i * 2] & 255) | pcm[i * 2 + 1] << 8);
            short next = i < 319 ? (short) ((pcm[i * 2 + 2] & 255) | pcm[i * 2 + 3] << 8) : sample;
            for (int j = 0; j < 3; j++) {
                float fraction = j / 3.0f;
                result[i * 3 + j] = (short) Math.clamp(Math.round(gain * (sample + (next - sample) * fraction)),
                        Short.MIN_VALUE, Short.MAX_VALUE);
            }
        }
        return result;
    }
}
