package dev.expertbridge.client;

import dev.onvoid.webrtc.media.audio.AudioProcessing;
import dev.onvoid.webrtc.media.audio.AudioProcessingConfig;
import dev.onvoid.webrtc.media.audio.AudioProcessingStreamConfig;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** WebRTC APM is confined to the capture worker. The output worker only supplies played PCM. */
final class VoiceProcessing implements AutoCloseable {
    record Options(boolean noiseSuppression, boolean echoCancellation, boolean automaticGain) {
        boolean enabled() { return noiseSuppression || echoCancellation || automaticGain; }
    }

    private record Playback(short[] stereo, int delay, long queuedAt) { }

    private static final int BLOCK_BYTES = VoiceInput.FRAME_BYTES / 2;
    private static final long MAX_REFERENCE_AGE = TimeUnit.MILLISECONDS.toNanos(200);
    // The remaining device latency is estimated by WebRTC from the signal.
    private static final int DEVICE_DELAY_ESTIMATE_MS = 40;
    private static final float ECHO_INPUT_LEVEL = .75f;
    private static final int ECHO_OUTPUT_GAIN_PERCENT = 200;
    private final AudioProcessing processor;
    private final AudioProcessingStreamConfig mono = new AudioProcessingStreamConfig(16_000, 1);
    private final boolean echoCancellation;
    private final boolean compensateEchoAttenuation;
    private final ArrayBlockingQueue<Playback> playback = new ArrayBlockingQueue<>(8);
    private final byte[] input = new byte[BLOCK_BYTES];
    private final byte[] output = new byte[BLOCK_BYTES];
    private final byte[] processed = new byte[VoiceInput.FRAME_BYTES];
    private final byte[] reference = new byte[BLOCK_BYTES];
    private final byte[] reverseOutput = new byte[BLOCK_BYTES];

    VoiceProcessing(Options options) {
        echoCancellation = options.echoCancellation();
        compensateEchoAttenuation = echoCancellation && !options.automaticGain();
        var config = new AudioProcessingConfig();
        config.echoCanceller.enabled = echoCancellation;
        config.echoCanceller.enforceHighPassFiltering = true;
        config.noiseSuppression.enabled = options.noiseSuppression();
        config.noiseSuppression.level = AudioProcessingConfig.NoiseSuppression.Level.MODERATE;
        config.gainControllerDigital.enabled = options.automaticGain();
        config.gainControllerDigital.adaptiveDigital.enabled = options.automaticGain();
        if (compensateEchoAttenuation) {
            // Reserve room for filter transients before restoring the processed speech level.
            config.captureLevelAdjustment.enabled = true;
            config.captureLevelAdjustment.preGainFactor = ECHO_INPUT_LEVEL;
        }
        processor = new AudioProcessing();
        try {
            processor.applyConfig(config);
        } catch (RuntimeException | LinkageError failure) {
            processor.dispose();
            throw failure;
        }
    }

    boolean needsReference() { return echoCancellation; }

    void played(short[] stereo, int delay) {
        var frame = new Playback(stereo, delay, System.nanoTime());
        if (!playback.offer(frame)) {
            playback.poll();
            playback.offer(frame);
        }
    }

    void process(byte[] pcm) {
        Playback frame = null;
        if (echoCancellation) {
            long now = System.nanoTime();
            do {
                frame = playback.poll();
            } while (frame != null && now - frame.queuedAt() > MAX_REFERENCE_AGE);
            if (frame != null) {
                long ageMs = TimeUnit.NANOSECONDS.toMillis(now - frame.queuedAt());
                processor.setStreamDelayMs(Math.clamp(frame.delay() + DEVICE_DELAY_ESTIMATE_MS - (int) ageMs, 0, 200));
            }
        }
        for (int offset = 0; offset < pcm.length; offset += BLOCK_BYTES) {
            if (echoCancellation) {
                for (int sample = 0; sample < BLOCK_BYTES; sample += 2) {
                    int index = offset + sample;
                    int value = frame == null ? 0 : (frame.stereo()[index] + frame.stereo()[index + 1]) / 2;
                    reference[sample] = (byte) value;
                    reference[sample + 1] = (byte) (value >> 8);
                }
                check(processor.processReverseStream(reference, mono, mono, reverseOutput));
            }
            System.arraycopy(pcm, offset, input, 0, BLOCK_BYTES);
            check(processor.processStream(input, mono, mono, output));
            System.arraycopy(output, 0, processed, offset, BLOCK_BYTES);
        }
        System.arraycopy(processed, 0, pcm, 0, pcm.length);
        if (compensateEchoAttenuation) VoiceInput.amplifyWithHeadroom(pcm, ECHO_OUTPUT_GAIN_PERCENT);
    }

    private static void check(int status) {
        if (status != 0) throw new IllegalStateException("WebRTC audio processing returned " + status);
    }

    @Override public void close() {
        playback.clear();
        processor.dispose();
    }
}
