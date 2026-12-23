package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import javax.sound.sampled.LineUnavailableException;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.openal.AL10.AL_FORMAT_MONO16;
import static org.lwjgl.openal.ALC10.alcGetInteger;
import static org.lwjgl.openal.ALC11.*;

/** Records a bounded voice note from the selected microphone. */
final class VoiceNoteCapture {
    private static final int HEADER_BYTES = 44;
    private static final int FRAME_LIMIT = 500;
    private final int limit;
    private final VoiceInput.Settings settings;
    private volatile boolean finished;
    private volatile boolean paused;
    private volatile int elapsedMillis;
    private volatile int waveHead;
    private final AtomicIntegerArray wave = new AtomicIntegerArray(24);

    VoiceNoteCapture(int limit, VoiceInput.Settings settings) {
        this.limit = limit;
        this.settings = settings;
    }

    void finish() { finished = true; }
    boolean paused() { return paused; }
    void togglePause() { paused = !paused; }
    int millis() { return elapsedMillis; }
    int bars() { return wave.length(); }
    int bar(int index) { return wave.get((waveHead + index) % wave.length()); }

    UiImageTransfer.Selection record() throws Exception {
        if (finished) return null;
        var live = ClientMultimedia.tapMicrophone();
        if (live != null) {
            try (live) { return recordFrames(live.rate, live::next); }
        }
        return recordFromDevice();
    }

    private UiImageTransfer.Selection recordFromDevice() throws Exception {
        VoiceInput selected;
        try {
            selected = VoiceInput.open(settings.device());
        } catch (LineUnavailableException unavailable) {
            if (!settings.device().isEmpty()) throw unavailable;
            try {
                return recordOpenAl();
            } catch (LineUnavailableException fallbackFailure) {
                unavailable.addSuppressed(fallbackFailure);
                throw unavailable;
            }
        }
        try (selected) { return recordFrames(selected.rate(), selected::nextRaw); }
    }

    private UiImageTransfer.Selection recordOpenAl() throws Exception {
        int rate = 48_000;
        int window = rate / 50;
        long device = alcCaptureOpenDevice((ByteBuffer) null, rate, AL_FORMAT_MONO16, window * 8);
        if (device == 0) throw new LineUnavailableException("Cannot open the default OpenAL microphone");
        try (var stack = MemoryStack.stackPush()) {
            var pcm = stack.mallocShort(window);
            var bytes = ByteBuffer.allocate(window * 2).order(ByteOrder.LITTLE_ENDIAN);
            alcCaptureStart(device);
            return recordFrames(rate, () -> {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!finished && alcGetInteger(device, ALC_CAPTURE_SAMPLES) < window) {
                    if (System.nanoTime() > deadline) throw new LineUnavailableException("No microphone PCM from OpenAL");
                    Thread.sleep(5);
                }
                if (finished) return null;
                alcCaptureSamples(device, pcm, window);
                bytes.clear();
                for (int i = 0; i < window; i++) bytes.putShort(pcm.get(i));
                return bytes.array();
            });
        } finally {
            alcCaptureStop(device);
            alcCaptureCloseDevice(device);
        }
    }

    private UiImageTransfer.Selection recordFrames(int rate, FrameReader reader) throws Exception {
        int frameBytes = rate / 25;
        int frames = Math.min(FRAME_LIMIT, (limit - HEADER_BYTES) / frameBytes);
        if (frames < 1) return null;
        var samples = new ByteArrayOutputStream(frames * frameBytes);
        int accepted = 0;
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
        while (accepted < frames && !finished && !Thread.currentThread().isInterrupted() && System.nanoTime() < deadline) {
            byte[] frame = reader.next();
            if (frame == null || finished || frame.length > limit - HEADER_BYTES - samples.size()) break;
            if (paused) continue;
            VoiceInput.amplifyWithHeadroom(frame, settings.gain());
            samples.writeBytes(frame);
            accepted++;
            elapsedMillis = samples.size() * 500 / rate;
            wave.set(waveHead % wave.length(), Math.clamp((int) Math.round(VoiceInput.level(frame) * 400), 0, 100));
            waveHead++;
        }
        if (Thread.currentThread().isInterrupted()) return null;
        if (samples.size() == 0 && !finished) throw new LineUnavailableException("Microphone returned no PCM");
        return samples.size() == 0 ? null
                : new UiImageTransfer.Selection(wav(samples.toByteArray(), rate), MediaView.Format.WAV, null);
    }

    @FunctionalInterface
    private interface FrameReader {
        byte[] next() throws Exception;
    }

    static final class LiveInput implements AutoCloseable {
        private final Object source;
        private final int rate;
        private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(8);
        private volatile boolean closed;

        LiveInput(Object source, int rate) { this.source = source; this.rate = rate; }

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

    static byte[] wav(byte[] samples, int rate) {
        return ByteBuffer.allocate(HEADER_BYTES + samples.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46464952).putInt(samples.length + 36).putInt(0x45564157)
                .putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
                .putInt(0x61746164).putInt(samples.length).put(samples).array();
    }
}
