package dev.expertbridge.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Presentations and physical variants for authoritative server mobs. */
public interface CustomMobs {
    enum Body { OVERLAY, REPLACE }

    enum Motion { IDLE, WALK, RUN, JUMP, FALL, SWIM, FLY, ATTACK, HURT, DEATH }

    enum EquipmentSlot { MAIN_HAND, OFF_HAND, HEAD, CHEST, LEGS, FEET, BODY, SADDLE }

    /** Selects a model on one rig node using an actual item from a native equipment slot. */
    record Equipment(EquipmentSlot slot, Map<ActionId, Integer> models) {
        public Equipment {
            Objects.requireNonNull(slot);
            models = Map.copyOf(models);
            if (models.isEmpty() || models.size() > 128 || models.values().stream().anyMatch(index -> index < 0 || index > 31))
                throw new IllegalArgumentException("Invalid mob equipment models");
        }
    }

    /** A layer of node-local transforms. Higher priority wins on nodes shared with another clip. */
    record Clip(Map<String, List<Visuals.Keyframe>> tracks, boolean loop, int priority) {
        public Clip {
            if (tracks.isEmpty() || tracks.size() > 32 || priority < 0 || priority > 255)
                throw new IllegalArgumentException("Invalid mob animation track count or priority");
            var validated = new java.util.LinkedHashMap<String, List<Visuals.Keyframe>>();
            tracks.forEach((node, frames) -> {
                Visuals.key(node);
                validated.put(node, Visuals.animationFrames(frames));
            });
            tracks = Map.copyOf(validated);
            if (tracks.values().stream().map(frames -> frames.getLast().millis()).distinct().count() != 1)
                throw new IllegalArgumentException("Mob animation tracks must share a duration");
        }

        public int durationMillis() { return tracks.values().iterator().next().getLast().millis(); }
    }

    record Variant(ActionId asset, double scale, Visuals.Transform transform, List<Visuals.Node> nodes,
                   Body body, Map<String, Clip> clips, Map<Motion, String> motion, Map<String, Equipment> equipment) {
        public Variant(ActionId asset, double scale, Visuals.Transform transform, List<Visuals.Node> nodes) {
            this(asset, scale, transform, nodes, Body.OVERLAY, Map.of(), Map.of());
        }

        public Variant(ActionId asset, double scale, Visuals.Transform transform, List<Visuals.Node> nodes,
                       Body body, Map<String, Clip> clips, Map<Motion, String> motion) {
            this(asset, scale, transform, nodes, body, clips, motion, Map.of());
        }

        public Variant {
            Objects.requireNonNull(asset);
            Objects.requireNonNull(transform);
            Objects.requireNonNull(body);
            nodes = List.copyOf(nodes);
            clips = Map.copyOf(clips);
            motion = Map.copyOf(motion);
            equipment = Map.copyOf(equipment);
            if (!Double.isFinite(scale) || scale < .0625 || scale > 16 || nodes.size() > 32
                    || nodes.stream().map(Visuals.Node::key).distinct().count() != nodes.size())
                throw new IllegalArgumentException("Invalid mob scale or model nodes");
            if (clips.size() > 32 || !clips.keySet().containsAll(motion.values()))
                throw new IllegalArgumentException("Invalid mob animation catalogue");
            clips.keySet().forEach(Visuals::key);
            if (equipment.size() > 32) throw new IllegalArgumentException("Invalid mob equipment track count");
            equipment.keySet().forEach(Visuals::key);
        }
    }

    record Definition(ActionId id, long revision, String entityType, Map<String, Variant> variants) {
        public Definition {
            Objects.requireNonNull(id);
            Visuals.resource(entityType);
            variants = Map.copyOf(variants);
            if (revision < 1 || variants.isEmpty() || variants.size() > 32
                    || variants.keySet().stream().anyMatch(key -> !key.matches("[a-z0-9_]{1,48}")))
                throw new IllegalArgumentException("Invalid mob definition or variants");
        }
    }

    record Position(UUID world, Visuals.Vec coordinates, float yaw, float pitch) {
        public Position {
            Objects.requireNonNull(world);
            Objects.requireNonNull(coordinates);
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch))
                throw new IllegalArgumentException("Non-finite mob rotation");
        }
    }

    record Bounds(double width, double height, double eyeHeight) {}

    Owner owner(String pluginName);
    Collection<Definition> definitions();

    interface Owner extends Subscription {
        /** Register a definition referencing assets already registered with Visuals. */
        void register(Definition definition);
        Optional<Mob> spawn(ActionId type, String variant, Position position);
        Optional<Mob> bind(UUID entity, ActionId type, String variant);
    }

    interface Mob extends Subscription {
        UUID entityId();
        long revision();
        String variant();
        Optional<Bounds> bounds();
        boolean setVariant(long expectedRevision, String variant);
        /** Start or restart a clip for all tracking viewers. The server owns the start time. */
        default boolean play(String clip, double speed) { return false; }
        /** Stop an active layer, including while a persistent entity's binding is suspended. */
        default boolean stop(String clip) { return false; }
    }
}
