package dev.expertbridge.api;

import dev.expertbridge.api.Animations.*;
import dev.expertbridge.api.Animations.Vector;

import java.util.*;

/** Maps an engine's parent-local deltas into a Bridge rig. The source already uses Bridge axes. */
public final class AnimationMapping {
    private final Rig rig;
    private final Map<String, String> bones;
    private final double blocksPerUnit;

    public AnimationMapping(Rig rig, Map<String, String> bones, double blocksPerUnit) {
        this.rig = Objects.requireNonNull(rig);
        this.bones = Map.copyOf(bones);
        if (!Double.isFinite(blocksPerUnit) || blocksPerUnit <= 0)
            throw new IllegalArgumentException("Invalid unit conversion");
        if (bones.size() > rig.bones().size()
                || new HashSet<>(bones.values()).size() != bones.size())
            throw new IllegalArgumentException("Bone mapping must be one-to-one");
        var targets = new HashSet<String>();
        rig.bones().forEach(bone -> targets.add(bone.id()));
        if (!targets.containsAll(bones.values()))
            throw new IllegalArgumentException("Mapping contains an unknown target bone");
        this.blocksPerUnit = blocksPerUnit;
    }

    /** Translation uses source units. Rotation, scale, visibility and bend use the public channel types. */
    public record SourcePose(
            Visuals.Vec translation,
            Quaternion rotation,
            Vector scale,
            Boolean visible,
            Float bend) {}

    public record SourceKey(int timeMs, SourcePose pose) {}

    public record SourceTrack(String bone, Interpolation interpolation, List<SourceKey> keys) {
        public SourceTrack {
            keys = List.copyOf(keys);
        }
    }

    public record Issue(String sourceBone, String detail) {}

    public record Report(Map<String, Transform> values, List<Issue> issues) {
        public Report {
            values = Map.copyOf(values);
            issues = List.copyOf(issues);
        }

        public boolean valid() {
            return issues.isEmpty();
        }
    }

    public Report validate(Map<String, SourcePose> source) {
        if (source.size() > Animations.MAX_BONES)
            throw new IllegalArgumentException("Source bone limit");
        var values = new LinkedHashMap<String, Transform>();
        var issues = new ArrayList<Issue>();
        source.forEach(
                (bone, pose) -> {
                    try {
                        String target = target(bone);
                        values.put(target, transform(target, pose));
                    } catch (IllegalArgumentException invalid) {
                        issues.add(new Issue(bone, invalid.getMessage()));
                    }
                });
        return new Report(values, issues);
    }

    public PoseFrame full(long revision, Map<String, SourcePose> source) {
        var report = validate(source);
        if (!report.valid())
            throw new IllegalArgumentException("Unsupported pose channels: " + report.issues());
        return PoseFrame.full(revision, report.values());
    }

    /** Converts declarative tracks. Invalid tracks fail with the original source name. */
    public Clip clip(ActionId id, int durationMs, List<SourceTrack> tracks, List<Marker> markers) {
        if (tracks.size() > Animations.MAX_BONES)
            throw new IllegalArgumentException("Source track limit");
        var converted = new ArrayList<Track>();
        int count = 0;
        for (var track : tracks) {
            if (track.keys().size() > Animations.MAX_KEYS - count)
                throw new IllegalArgumentException("Source key limit");
            count += track.keys().size();
            try {
                String target = target(track.bone());
                var keys = new ArrayList<Key>();
                for (var key : track.keys())
                    keys.add(new Key(key.timeMs(), transform(target, key.pose())));
                converted.add(new Track(target, track.interpolation(), keys));
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException(
                        "Invalid source track " + track.bone() + ": " + invalid.getMessage(),
                        invalid);
            }
        }
        return new Clip(id, rig, durationMs, converted, markers);
    }

    private String target(String source) {
        String target = bones.get(source);
        if (target == null) throw new IllegalArgumentException("Unmapped source bone");
        return target;
    }

    private Transform transform(String target, SourcePose pose) {
        if (pose == null) throw new IllegalArgumentException("Missing source pose");
        var position = pose.translation();
        var translation =
                position == null
                        ? null
                        : new Vector(
                                (float) (position.x() * blocksPerUnit),
                                (float) (position.y() * blocksPerUnit),
                                (float) (position.z() * blocksPerUnit));
        var mapped =
                new Transform(
                        translation, pose.rotation(), pose.scale(), pose.visible(), pose.bend());
        rig.validate(Map.of(target, mapped));
        return mapped;
    }
}
