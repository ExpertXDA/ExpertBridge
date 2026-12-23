package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;

/** Conversion between the two 20 ms PCM formats used by the voice relay. */
public final class VoicePcm {
    private VoicePcm() { }

    static boolean hasSpeechEnergy(byte[] pcm) {
        long energy = 0;
        int samples = 0;
        for (int i = 0; i + 1 < pcm.length; i += 16) {
            int amplitude = sample(pcm, i);
            energy += amplitude * amplitude;
            samples++;
        }
        return samples > 0 && energy > 160L * 160 * samples;
    }

    public static Frame legacy(Frame frame) {
        if (frame.format() != Format.PCM_48K_MONO) return frame;
        byte[] source = frame.payload();
        byte[] pcm = new byte[Format.PCM_16K_MONO.limit()];
        for (int i = 0; i < pcm.length; i += 2) {
            int sample = (sample(source, i * 3) + sample(source, i * 3 + 2) + sample(source, i * 3 + 4)) / 3;
            pcm[i] = (byte) sample;
            pcm[i + 1] = (byte) (sample >> 8);
        }
        return new Frame(Format.PCM_16K_MONO, frame.sequence(), pcm);
    }

    public static byte[] encode48k(short[] audio, int channels) {
        if (audio == null || audio.length != 960 * channels || channels < 1 || channels > 2) return null;
        byte[] pcm = new byte[Format.PCM_48K_MONO.limit()];
        for (int i = 0; i < 960; i++) {
            int sample = channels == 1 ? audio[i] : (audio[i * 2] + audio[i * 2 + 1]) / 2;
            pcm[i * 2] = (byte) sample;
            pcm[i * 2 + 1] = (byte) (sample >> 8);
        }
        return pcm;
    }

    public static short[] decode48k(Frame frame, float gain) {
        var result = new short[960];
        byte[] pcm = frame.payload();
        if (frame.format() == Format.PCM_48K_MONO) {
            for (int i = 0; i < result.length; i++) result[i] = scaled(sample(pcm, i * 2) * gain);
            return result;
        }
        if (frame.format() != Format.PCM_16K_MONO) throw new IllegalArgumentException("Expected voice PCM");
        for (int i = 0; i < 320; i++) {
            short first = sample(pcm, i * 2);
            short next = i < 319 ? sample(pcm, i * 2 + 2) : first;
            for (int j = 0; j < 3; j++) result[i * 3 + j] = scaled(gain * (first + (next - first) * (j / 3f)));
        }
        return result;
    }

    private static short sample(byte[] pcm, int offset) {
        return (short) ((pcm[offset] & 255) | pcm[offset + 1] << 8);
    }

    private static short scaled(float value) {
        return (short) Math.clamp(Math.round(value), Short.MIN_VALUE, Short.MAX_VALUE);
    }
}
