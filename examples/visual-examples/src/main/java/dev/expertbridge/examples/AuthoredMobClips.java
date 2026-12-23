package dev.expertbridge.examples;

import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.Visuals;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads the bounded clip table produced by the offline GLB companion exporter. */
final class AuthoredMobClips {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private record Clip(String name, boolean loop, int priority, Map<String, List<Visuals.Keyframe>> tracks) {}

    private AuthoredMobClips() {}

    static Map<String, CustomMobs.Clip> read(Path file, String bundleHash) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(file)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("mob-clips.tsv exceeds 2 MiB");
        var lines = new String(bytes, StandardCharsets.US_ASCII).lines().toList();
        if (lines.isEmpty() || !lines.getFirst().equals("bridge-mob-clips-v1\t" + bundleHash))
            throw new IOException("mob-clips.tsv belongs to a different catalog or format version");
        var clips = new LinkedHashMap<String, CustomMobs.Clip>();
        Clip clip = null;
        List<Visuals.Keyframe> frames = null;
        for (int line = 1; line < lines.size(); line++) {
            var fields = lines.get(line).split("\t", -1);
            try {
                switch (fields[0]) {
                    case "clip" -> {
                        if (fields.length != 4 || !(fields[2].equals("true") || fields[2].equals("false")))
                            throw new IllegalArgumentException("Expected clip name, loop and priority");
                        if (clip != null) add(clips, clip);
                        Visuals.key(fields[1]);
                        clip = new Clip(fields[1], Boolean.parseBoolean(fields[2]), Integer.parseInt(fields[3]),
                                new LinkedHashMap<>());
                        frames = null;
                    }
                    case "track" -> {
                        if (clip == null || fields.length != 2 || clip.tracks().size() >= 32)
                            throw new IllegalArgumentException("Expected a track in a clip with space for it");
                        Visuals.key(fields[1]);
                        frames = new ArrayList<>();
                        if (clip.tracks().putIfAbsent(fields[1], frames) != null)
                            throw new IllegalArgumentException("Repeated track " + fields[1]);
                    }
                    case "frame" -> {
                        if (frames == null || fields.length != 10 || frames.size() >= 16)
                            throw new IllegalArgumentException("Expected a frame in a track with space for it");
                        double scale = Double.parseDouble(fields[9]);
                        var pose = new Visuals.Transform(
                                new Visuals.Vec(Double.parseDouble(fields[2]), Double.parseDouble(fields[3]), Double.parseDouble(fields[4])),
                                new Visuals.Rotation(Float.parseFloat(fields[5]), Float.parseFloat(fields[6]),
                                        Float.parseFloat(fields[7]), Float.parseFloat(fields[8])),
                                new Visuals.Vec(scale, scale, scale));
                        frames.add(new Visuals.Keyframe(Integer.parseInt(fields[1]), pose));
                    }
                    default -> throw new IllegalArgumentException("Unknown row type " + fields[0]);
                }
            } catch (IllegalArgumentException invalid) {
                throw new IOException("mob-clips.tsv line " + (line + 1) + ": " + invalid.getMessage(), invalid);
            }
        }
        if (clip == null) throw new IOException("mob-clips.tsv has no clips");
        add(clips, clip);
        return Map.copyOf(clips);
    }

    private static void add(Map<String, CustomMobs.Clip> clips, Clip clip) {
        if (clips.size() >= 32 || clips.containsKey(clip.name()))
            throw new IllegalArgumentException("Clip limit or duplicate clip " + clip.name());
        clips.put(clip.name(), new CustomMobs.Clip(clip.tracks(), clip.loop(), clip.priority()));
    }
}
