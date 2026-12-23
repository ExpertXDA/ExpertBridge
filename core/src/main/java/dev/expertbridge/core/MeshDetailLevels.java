package dev.expertbridge.core;

import dev.expertbridge.api.VisualMesh;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Indexes authored distance variants embedded as parts of the same mesh asset. */
public final class MeshDetailLevels {
    private static final Pattern KEY = Pattern.compile("lod/([1-9][0-9]{0,2})/([a-z0-9_./-]+)");

    private MeshDetailLevels() {}

    record Key(String group, int distance) {}

    public record Level(int distance, VisualMesh.Part part) {
        public boolean reaches(double distanceSquared) { return distanceSquared >= distance * distance; }
    }

    static Key parse(String key) {
        if (!key.startsWith("lod/")) return null;
        var match = KEY.matcher(key);
        if (!match.matches()) return null;
        int distance = Integer.parseInt(match.group(1));
        String group = match.group(2);
        return distance < 4 || distance > 256 || group.startsWith("lod/") ? null : new Key(group, distance);
    }

    public static Map<String, List<Level>> index(VisualMesh.Asset mesh, Map<VisualMesh.Part, MeshPoseClip> clips) {
        Map<String, VisualMesh.Part> parts = null;
        var levels = new HashMap<String, List<Level>>();
        for (var part : mesh.parts()) {
            var detail = parse(part.key());
            if (detail == null) continue;
            if (parts == null) {
                parts = new HashMap<>();
                for (var source : mesh.parts()) parts.put(source.key(), source);
            }
            var base = parts.get(detail.group());
            if (base == null || part.triangles().size() >= base.triangles().size()
                    || !compatible(clips.get(base), clips.get(part))) continue;
            levels.computeIfAbsent(detail.group(), ignored -> new ArrayList<>()).add(new Level(detail.distance(), part));
        }
        levels.replaceAll((key, candidates) -> {
            candidates.sort(Comparator.comparingInt(Level::distance));
            var selected = new ArrayList<Level>();
            int triangles = Integer.MAX_VALUE;
            for (var level : candidates) {
                int count = level.part().triangles().size();
                if (count >= triangles) continue;
                selected.add(level);
                triangles = count;
            }
            return List.copyOf(selected);
        });
        return Map.copyOf(levels);
    }

    private static boolean compatible(MeshPoseClip base, MeshPoseClip detail) {
        if (base == null || detail == null) return base == detail;
        return base.millis() == detail.millis() && base.loop() == detail.loop()
                && base.frames().size() == detail.frames().size();
    }
}
