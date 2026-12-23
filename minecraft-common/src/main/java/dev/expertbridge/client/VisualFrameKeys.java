package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.Instance;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Reuses render addresses while an instance is present instead of formatting those addresses per frame. */
final class VisualFrameKeys {
    record Track(UUID instance, String part) {}

    private final Map<UUID, InstanceKeys> instances = new HashMap<>();

    InstanceKeys instance(Instance instance) {
        var known = instances.get(instance.id());
        if (known == null || known.generation != instance.generation() || !known.asset.equals(instance.asset())) {
            known = new InstanceKeys(instance);
            instances.put(instance.id(), known);
        }
        return known;
    }

    void remove(UUID id) {
        instances.remove(id);
    }

    boolean hasPose(Instance instance, String part) {
        var known = instances.get(instance.id());
        return known != null && known.generation == instance.generation() && known.asset.equals(instance.asset())
                && known.cachedPose(part) != null;
    }

    void retain(Set<UUID> live) {
        instances.keySet().retainAll(live);
    }

    void beginFrame(Set<UUID> live) {
        retain(live);
        instances.forEach((id, instance) -> {
            instance.rootPose = null;
            instance.parts.forEach((name, part) -> part.pose = null);
        });
    }

    void forEachPose(BiConsumer<Track, VisualPose> consumer) {
        for (var instance : instances.values()) {
            if (instance.rootPose != null) consumer.accept(new Track(instance.id, "@"), instance.rootPose);
            for (var part : instance.parts.values())
                if (part.pose != null) consumer.accept(part.track(), part.pose);
        }
    }

    void clear() {
        instances.clear();
    }

    static final class InstanceKeys {
        private final UUID id;
        private final long generation;
        private final ActionId asset;
        private final String prefix;
        private final Map<String, PartKeys> parts = new HashMap<>();
        VisualPose rootPose;

        private InstanceKeys(Instance instance) {
            id = instance.id();
            generation = instance.generation();
            asset = instance.asset();
            prefix = id + "/";
        }

        PartKeys part(String name) {
            var known = parts.get(name);
            if (known != null) return known;
            var keys = new PartKeys(new Track(id, name), prefix + name + "/");
            parts.put(name, keys);
            return keys;
        }

        VisualPose cachedPose(String name) {
            var part = parts.get(name);
            return part == null ? null : part.pose;
        }
    }

    static final class PartKeys {
        private final Track track;
        private final String prefix;
        private final String first;
        private String tail;
        private String[] segments;
        private String[] path;
        VisualPose pose;

        private PartKeys(Track track, String prefix) {
            this.track = track;
            this.prefix = prefix;
            first = prefix + "0";
        }

        Track track() { return track; }
        String prefix() { return prefix; }
        String first() { return first; }

        String tail() {
            if (tail == null) tail = prefix + "tail";
            return tail;
        }

        String segment(int index) {
            if (index == 0) return first;
            if (segments == null) segments = new String[24];
            var key = segments[index];
            if (key == null) segments[index] = key = prefix + index;
            return key;
        }

        String path(int index) {
            if (path == null) path = new String[8];
            var key = path[index];
            if (key == null) path[index] = key = prefix + "path/" + index;
            return key;
        }
    }
}
