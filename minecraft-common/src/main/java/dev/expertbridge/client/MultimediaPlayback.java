package dev.expertbridge.client;

import java.nio.IntBuffer;
import java.util.ArrayDeque;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.EXTThreadLocalContext;
import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

/** Uses the same OpenAL output selection as Minecraft, with short, bounded buffers. */
final class MultimediaPlayback implements AutoCloseable {
    private final long device;
    private long context;
    private int source;
    private final int[] buffers = new int[4];
    private final ArrayDeque<Integer> free = new ArrayDeque<>();

    MultimediaPlayback(String selectedDevice) {
        device = alcOpenDevice(selectedDevice.isBlank() ? null : selectedDevice);
        if (device == 0) throw new IllegalStateException("Cannot open multimedia audio output");
        try {
            var capabilities = ALC.createCapabilities(device);
            if (!capabilities.ALC_EXT_thread_local_context)
                throw new IllegalStateException("OpenAL thread-local context unavailable");
            context = alcCreateContext(device, (IntBuffer) null);
            if (context == 0 || !EXTThreadLocalContext.alcSetThreadContext(context))
                throw new IllegalStateException("Cannot create multimedia playback context");
            AL.createCapabilities(capabilities);
            source = alGenSources();
            alSourcei(source, AL_SOURCE_RELATIVE, AL_TRUE);
            alSourcef(source, AL_ROLLOFF_FACTOR, 0);
            alGenBuffers(buffers);
            for (int buffer : buffers) free.addLast(buffer);
            if (alGetError() != AL_NO_ERROR) throw new IllegalStateException("Cannot allocate multimedia playback buffers");
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    void submit(short[] audio) throws InterruptedException { submit(audio, 16_000); }

    void submit(short[] audio, int rate) throws InterruptedException {
        while (free.isEmpty()) {
            reap();
            if (free.isEmpty()) Thread.sleep(2);
        }
        int buffer = free.removeFirst();
        alBufferData(buffer, AL_FORMAT_STEREO16, audio, rate);
        alSourceQueueBuffers(source, buffer);
        if (alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING) alSourcePlay(source);
        if (alGetError() != AL_NO_ERROR) throw new IllegalStateException("OpenAL media buffer failed");
    }

    void playVoiceNote(short[] samples, int rate, java.util.function.IntConsumer progress) throws InterruptedException {
        playVoiceNote(samples, rate, 0, 1, progress);
    }

    void playVoiceNote(short[] samples, int rate, int frame, float speed,
                       java.util.function.IntConsumer progress) throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) return;
        int buffer = free.removeFirst();
        alBufferData(buffer, AL_FORMAT_MONO16, samples, rate);
        alSourcei(source, AL_BUFFER, buffer);
        alSourcei(source, org.lwjgl.openal.AL11.AL_SAMPLE_OFFSET, Math.clamp(frame, 0, samples.length - 1));
        alSourcef(source, AL_PITCH, speed);
        alSourcef(source, AL_GAIN, VoiceNoteVolume.percent() / 100f);
        alSourcePlay(source);
        if (alGetError() != AL_NO_ERROR) throw new IllegalStateException("OpenAL voice playback failed");
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2)
                + (long) (samples.length * 1_000_000_000d / rate / speed);
        while (alGetSourcei(source, AL_SOURCE_STATE) == AL_PLAYING) {
            alSourcef(source, AL_GAIN, VoiceNoteVolume.percent() / 100f);
            progress.accept(alGetSourcei(source, org.lwjgl.openal.AL11.AL_SAMPLE_OFFSET));
            if (System.nanoTime() > deadline) throw new IllegalStateException("Voice playback timed out");
            Thread.sleep(16);
        }
        progress.accept(samples.length);
    }

    int queuedDelayBeforeLastFrame() {
        int queued = alGetSourcei(source, AL_BUFFERS_QUEUED);
        int played = alGetSourcei(source, AL_BUFFERS_PROCESSED);
        return Math.max(0, queued - played - 1) * 20;
    }

    private void reap() {
        int count = alGetSourcei(source, AL_BUFFERS_PROCESSED);
        for (int i = 0; i < count; i++) free.addLast(alSourceUnqueueBuffers(source));
        if (alGetError() != AL_NO_ERROR) throw new IllegalStateException("OpenAL media queue failed");
    }

    @Override public void close() {
        try {
            if (source != 0) {
                alSourceStop(source);
                alDeleteSources(source);
                for (int buffer : buffers) if (buffer != 0) alDeleteBuffers(buffer);
            }
        } finally {
            if (context != 0) {
                if (EXTThreadLocalContext.alcGetThreadContext() == context) {
                    EXTThreadLocalContext.alcSetThreadContext(0);
                    AL.setCurrentThread(null);
                }
                alcDestroyContext(context);
            }
            alcCloseDevice(device);
        }
    }
}
