package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.LineUnavailableException;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.openal.AL10.AL_FORMAT_MONO16;
import static org.lwjgl.openal.ALC10.alcGetInteger;
import static org.lwjgl.openal.ALC11.*;

/** Records a bounded voice note from the selected microphone. */
final class VoiceNoteCapture {
    private static final int HEADER_BYTES = 44;
    private static final int FRAME_LIMIT = 500;
    private final int frames;
    private final VoiceInput.Settings settings;
    private volatile boolean finished;

    VoiceNoteCapture(int limit, VoiceInput.Settings settings) {
        frames = Math.min(FRAME_LIMIT, (limit - HEADER_BYTES) / VoiceInput.FRAME_BYTES);
        this.settings = settings;
    }

    void finish() { finished = true; }

    UiImageTransfer.Selection record() throws Exception {
        if (finished || frames < 1) return null;
        var samples = new ByteArrayOutputStream(frames * VoiceInput.FRAME_BYTES);
        var live = ClientMultimedia.tapMicrophone();
        if (live != null) {
            try (live) { recordFrames(samples, live::next); }
        } else {
            recordFromDevice(samples);
        }
        if (Thread.currentThread().isInterrupted()) return null;
        if (samples.size() == 0 && !finished) throw new LineUnavailableException("Microphone returned no PCM");
        if (samples.size() == 0) return null;
        return new UiImageTransfer.Selection(wav(samples.toByteArray()), MediaView.Format.WAV, null);
    }

    private void recordFromDevice(ByteArrayOutputStream samples) throws Exception {
        VoiceInput selected;
        try {
            selected = VoiceInput.open(settings.device());
        } catch (LineUnavailableException unavailable) {
            // Match the system default without overriding a deliberately selected device.
            if (!settings.device().isEmpty()) throw unavailable;
            try {
                recordOpenAl(samples);
            } catch (LineUnavailableException fallbackFailure) {
                unavailable.addSuppressed(fallbackFailure);
                throw unavailable;
            }
            return;
        }
        try (selected) { recordFrames(samples, selected::next); }
    }

    private void recordOpenAl(ByteArrayOutputStream samples) throws Exception {
        int rate = 48_000;
        int window = rate / 50;
        long device = alcCaptureOpenDevice((ByteBuffer) null, rate, AL_FORMAT_MONO16, window * 8);
        if (device == 0) throw new LineUnavailableException("Cannot open the default OpenAL microphone");
        try (var stack = MemoryStack.stackPush()) {
            var pcm = stack.mallocShort(window);
            var bytes = ByteBuffer.allocate(window * 2).order(ByteOrder.LITTLE_ENDIAN);
            alcCaptureStart(device);
            recordFrames(samples, () -> {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!finished && alcGetInteger(device, ALC_CAPTURE_SAMPLES) < window) {
                    if (System.nanoTime() > deadline) throw new LineUnavailableException("No microphone PCM from OpenAL");
                    Thread.sleep(5);
                }
                if (finished) return null;
                alcCaptureSamples(device, pcm, window);
                bytes.clear();
                for (int i = 0; i < window; i++) bytes.putShort(pcm.get(i));
                return VoiceInput.normalize(bytes.array(), 1);
            });
        } finally {
            alcCaptureStop(device);
            alcCaptureCloseDevice(device);
        }
    }

    private void recordFrames(ByteArrayOutputStream samples, FrameReader reader) throws Exception {
        for (int i = 0; i < frames && !finished && !Thread.currentThread().isInterrupted(); i++) {
            byte[] frame = reader.next();
            if (frame == null) break;
            VoiceInput.amplify(frame, settings.gain());
            samples.writeBytes(frame);
        }
    }

    @FunctionalInterface
    private interface FrameReader {
        byte[] next() throws Exception;
    }

    static final class LiveInput implements AutoCloseable {
        private final Object source;
        private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(8);
        private volatile boolean closed;

        LiveInput(Object source) { this.source = source; }

        void offer(Object source, byte[] frame) {
            if (this.source == source && !closed) frames.offer(frame.clone());
        }

        void sourceClosed(Object source) {
            if (this.source == source) close();
        }

        byte[] next() throws InterruptedException {
            return closed ? null : frames.poll(500, TimeUnit.MILLISECONDS);
        }

        @Override public void close() {
            closed = true;
            ClientMultimedia.releaseNoteInput(this);
        }
    }

    static byte[] wav(byte[] samples) {
        return ByteBuffer.allocate(HEADER_BYTES + samples.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46464952).putInt(samples.length + 36).putInt(0x45564157)
                .putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16)
                .putInt(0x61746164).putInt(samples.length).put(samples).array();
    }
}
