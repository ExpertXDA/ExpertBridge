package dev.expertbridge.client;

import java.util.Arrays;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

/** Captures 20 ms audio windows and normalizes them to the Bridge voice format. */
final class VoiceInput implements AutoCloseable {
    static final int FRAME_BYTES = 640;
    private static final int[] RATES = {16_000, 48_000, 44_100};

    record Device(String id, String name) { }

    record Settings(String device, boolean activation, int threshold, int gain, VoiceProcessing.Options processing) {
        static Settings read() {
            return new Settings(ClientUiPreferences.get("media.microphone.device", ""),
                    Boolean.parseBoolean(ClientUiPreferences.get("media.microphone.activation", "false")),
                    integer("media.microphone.threshold", 4, 1, 20),
                    integer("media.microphone.gain", 100, 50, 300),
                    new VoiceProcessing.Options(processingEnabled("noise-suppression"),
                            processingEnabled("echo-cancellation"), processingEnabled("automatic-gain")));
        }

        void save() {
            ClientUiPreferences.setAll(java.util.Map.of(
                    "media.microphone.device", device,
                    "media.microphone.activation", Boolean.toString(activation),
                    "media.microphone.threshold", Integer.toString(threshold),
                    "media.microphone.gain", Integer.toString(gain),
                    "media.microphone.noise-suppression", Boolean.toString(processing.noiseSuppression()),
                    "media.microphone.echo-cancellation", Boolean.toString(processing.echoCancellation()),
                    "media.microphone.automatic-gain", Boolean.toString(processing.automaticGain())));
        }

        private static boolean processingEnabled(String key) {
            return Boolean.parseBoolean(ClientUiPreferences.get("media.microphone." + key, "false"));
        }

        private static int integer(String key, int fallback, int minimum, int maximum) {
            try { return Math.clamp(Integer.parseInt(ClientUiPreferences.get(key, Integer.toString(fallback))), minimum, maximum); }
            catch (NumberFormatException ignored) { return fallback; }
        }
    }

    static final class Gate {
        private static final int HOLD_FRAMES = 8;
        private int remaining;

        boolean audible(double level, int threshold) {
            if (level * 100 >= threshold) remaining = HOLD_FRAMES + 1;
            if (remaining == 0) return false;
            remaining--;
            return true;
        }
    }

    private final TargetDataLine line;
    private final byte[] bytes;
    private final int channels;

    private VoiceInput(TargetDataLine line) {
        this.line = line;
        var format = line.getFormat();
        channels = format.getChannels();
        bytes = new byte[(int) format.getSampleRate() / 50 * format.getFrameSize()];
    }

    static List<Device> devices() {
        return Arrays.stream(AudioSystem.getMixerInfo())
                .filter(info -> Arrays.stream(AudioSystem.getMixer(info).getTargetLineInfo())
                        .anyMatch(line -> TargetDataLine.class.isAssignableFrom(line.getLineClass())))
                .map(info -> new Device(identifier(info), info.getName())).distinct().toList();
    }

    private static String identifier(Mixer.Info info) {
        return info.getName() + "\u001f" + info.getVendor() + "\u001f" + info.getDescription() + "\u001f" + info.getVersion();
    }

    static VoiceInput open(String device) throws LineUnavailableException {
        Mixer.Info preferred = null;
        if (!device.isEmpty()) {
            var matching = Arrays.stream(AudioSystem.getMixerInfo())
                    .filter(info -> identifier(info).equals(device)).limit(2).toList();
            if (matching.size() != 1) throw new LineUnavailableException("Selected microphone unavailable");
            preferred = matching.getFirst();
        }
        for (int rate : RATES) {
            for (int channels = 1; channels <= 2; channels++) {
                var format = new AudioFormat(rate, 16, channels, true, false);
                var info = new DataLine.Info(TargetDataLine.class, format);
                var mixer = preferred == null ? null : AudioSystem.getMixer(preferred);
                if (mixer == null ? !AudioSystem.isLineSupported(info) : !mixer.isLineSupported(info)) continue;
                TargetDataLine candidate = null;
                try {
                    candidate = AudioSystem.getTargetDataLine(format, preferred);
                    candidate.open(format, rate / 50 * format.getFrameSize() * 4);
                    if (!format.matches(candidate.getFormat())) {
                        candidate.close();
                        continue;
                    }
                    candidate.start();
                    return new VoiceInput(candidate);
                } catch (LineUnavailableException | IllegalArgumentException unavailable) {
                    if (candidate != null) candidate.close();
                } catch (RuntimeException failure) {
                    if (candidate != null) candidate.close();
                    throw failure;
                }
            }
        }
        throw new LineUnavailableException("No compatible microphone PCM format");
    }

    byte[] next() {
        if (line.read(bytes, 0, bytes.length) != bytes.length) return null;
        return normalize(bytes, channels);
    }

    static byte[] normalize(byte[] input, int channels) {
        int frames = input.length / (2 * channels);
        if (frames == 320 && channels == 1) return input.clone();
        var output = new byte[FRAME_BYTES];
        for (int destination = 0; destination < 320; destination++) {
            int start = destination * frames / 320;
            int end = (destination + 1) * frames / 320;
            int sum = 0;
            for (int offset = start * channels * 2; offset < end * channels * 2; offset += 2)
                sum += sample(input, offset);
            store(output, destination * 2, sum / ((end - start) * channels));
        }
        return output;
    }

    static double level(byte[] pcm) {
        long squareSum = 0;
        for (int offset = 0; offset < pcm.length; offset += 2) {
            int value = sample(pcm, offset);
            squareSum += (long) value * value;
        }
        return Math.sqrt(squareSum / (pcm.length / 2.0)) / 32768;
    }

    static void amplify(byte[] pcm, int gain) {
        if (gain == 100) return;
        for (int offset = 0; offset < pcm.length; offset += 2)
            store(pcm, offset, Math.clamp(sample(pcm, offset) * gain / 100, Short.MIN_VALUE, Short.MAX_VALUE));
    }

    static void amplifyWithHeadroom(byte[] pcm, int gain) {
        int peak = 1;
        for (int offset = 0; offset < pcm.length; offset += 2)
            peak = Math.max(peak, Math.abs(sample(pcm, offset)));
        amplify(pcm, Math.min(gain, Short.MAX_VALUE * 98 / peak));
    }

    private static int sample(byte[] bytes, int offset) {
        return (short) ((bytes[offset] & 255) | bytes[offset + 1] << 8);
    }

    private static void store(byte[] bytes, int offset, int sample) {
        bytes[offset] = (byte) sample;
        bytes[offset + 1] = (byte) (sample >> 8);
    }

    @Override public void close() { line.close(); }
}
