package dev.expertbridge.api;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side physical block registry. Block coordinates and states are authoritative.
 * The server platform validates each carrier and owns collision, breaking and ray selection.
 */
public interface CustomBlocks {
    record Position(UUID world, int x, int y, int z) {
        public Position {
            Objects.requireNonNull(world);
        }
    }

    /** A clip of absolute block-local transforms. A one-shot holds its last frame. */
    record Animation(List<Visuals.Keyframe> frames, boolean loop) {
        public Animation { frames = Visuals.animationFrames(frames); }

        public int durationMillis() { return frames.getLast().millis(); }
    }

    /** An alternate item model for viewers at or beyond the specified distance in blocks. */
    record Detail(int fromDistance, ActionId itemModel) {
        public Detail {
            Visuals.detailDistance(fromDistance);
            Objects.requireNonNull(itemModel);
        }
    }

    /** A native resource-pack item model drawn at the centre of the physical block. */
    record Model(ActionId itemModel, Visuals.Transform transform, boolean replaceCarrier, Optional<Animation> animation,
                 List<Detail> details) {
        public static final int MAX_DETAILS = 4;

        public Model(ActionId itemModel, Visuals.Transform transform, boolean replaceCarrier) {
            this(itemModel, transform, replaceCarrier, Optional.empty());
        }

        public Model(ActionId itemModel, Visuals.Transform transform, boolean replaceCarrier, Optional<Animation> animation) {
            this(itemModel, transform, replaceCarrier, animation, List.of());
        }

        public Model {
            Objects.requireNonNull(itemModel);
            Objects.requireNonNull(transform);
            Objects.requireNonNull(animation);
            details = List.copyOf(details);
            if (details.size() > MAX_DETAILS) throw new IllegalArgumentException("Block model detail limit");
            int previous = 0;
            for (var detail : details) {
                if (detail.fromDistance() <= previous) throw new IllegalArgumentException("Block detail distances must increase");
                previous = detail.fromDistance();
            }
        }
    }

    sealed interface Value permits Flag, IntegerValue, DecimalValue, Text {}
    record Flag(boolean value) implements Value {}
    record IntegerValue(int value) implements Value {}
    record DecimalValue(double value) implements Value {
        public DecimalValue {
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite block property");
        }
    }
    record Text(String value) implements Value {
        public Text {
            if (value.length() > 128) throw new IllegalArgumentException("Block property text exceeds 128 characters");
        }
    }

    enum SoundAction { PLACE, USE, BREAK }

    record SoundCue(ActionId sound, float volume, float pitch) {
        public SoundCue {
            Objects.requireNonNull(sound);
            if (!Float.isFinite(volume) || volume <= 0 || volume > 4
                    || !Float.isFinite(pitch) || pitch < .5f || pitch > 2f)
                throw new IllegalArgumentException("Invalid block sound volume or pitch");
        }
    }

    enum Face { NORTH, EAST, SOUTH, WEST, UP, DOWN }
    enum Hand { MAIN, OFF }

    /** Inclusive block-local bounds in the same axes as the world. The first matching region wins. */
    record Region(String id, Visuals.Vec minimum, Visuals.Vec maximum) {
        public Region {
            Visuals.key(id);
            Objects.requireNonNull(minimum);
            Objects.requireNonNull(maximum);
            if (!validAxis(minimum.x(), maximum.x()) || !validAxis(minimum.y(), maximum.y())
                    || !validAxis(minimum.z(), maximum.z()))
                throw new IllegalArgumentException("Invalid local block region bounds");
        }

        private static boolean validAxis(double min, double max) { return min >= 0 && max <= 2 && min < max; }

        public boolean contains(Visuals.Vec point) {
            double tolerance = 1e-5;
            return point.x() >= minimum.x() - tolerance && point.x() <= maximum.x() + tolerance
                    && point.y() >= minimum.y() - tolerance && point.y() <= maximum.y() + tolerance
                    && point.z() >= minimum.z() - tolerance && point.z() <= maximum.z() + tolerance;
        }
    }

    record Hit(Visuals.Vec point, Face face, Hand hand, Optional<String> region) {
        public Hit {
            Objects.requireNonNull(point);
            Objects.requireNonNull(face);
            Objects.requireNonNull(hand);
            Objects.requireNonNull(region);
            region.ifPresent(Visuals::key);
        }
    }

    record Behavior(List<Region> regions, Map<SoundAction, SoundCue> sounds) {
        public static final Behavior DEFAULT = new Behavior(List.of(), Map.of());

        public Behavior {
            regions = List.copyOf(regions);
            sounds = Map.copyOf(sounds);
            if (regions.size() > 32 || regions.stream().map(Region::id).distinct().count() != regions.size())
                throw new IllegalArgumentException("Invalid block interaction regions");
        }
    }

    /** Human-readable definition metadata exposed to consumers of the registry. */
    record Description(String name, String description) {
        public Description {
            if (name.isBlank() || name.length() > 128 || description.length() > 1024)
                throw new IllegalArgumentException("Invalid block name or description");
        }
    }

    /**
     * Each native state group opts its states into tracking native changes between their exact carrier
     * variants of the same material. A carrier variant outside the group has native presentation.
     * Water buckets can fill or drain a carrier when the resulting waterlogged variant is in the group.
     * The owner can veto the proposed change through an {@link EventKind#ENVIRONMENT} event before it occurs.
     * Replacing a definition leaves persisted carriers in place. A saved carrier must match the
     * current state definition before its model can be displayed.
     */
    record Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers,
                      Map<String, Model> models, Map<String, Value> defaults, Optional<ActionId> placementItem,
                      Behavior behavior, Optional<Description> description, List<Set<String>> nativeStateGroups) {
        public Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers) {
            this(id, revision, defaultState, carriers, Map.of(), Map.of(), Optional.empty(), Behavior.DEFAULT);
        }

        public Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers,
                          Map<String, Model> models, Map<String, Value> defaults) {
            this(id, revision, defaultState, carriers, models, defaults, Optional.empty(), Behavior.DEFAULT);
        }

        public Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers,
                          Map<String, Model> models, Map<String, Value> defaults, Optional<ActionId> placementItem) {
            this(id, revision, defaultState, carriers, models, defaults, placementItem, Behavior.DEFAULT);
        }

        public Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers,
                          Map<String, Model> models, Map<String, Value> defaults, Optional<ActionId> placementItem,
                          Behavior behavior) {
            this(id, revision, defaultState, carriers, models, defaults, placementItem, behavior, Optional.empty());
        }

        public Definition(ActionId id, long revision, String defaultState, Map<String, String> carriers,
                          Map<String, Model> models, Map<String, Value> defaults, Optional<ActionId> placementItem,
                          Behavior behavior, Optional<Description> description) {
            this(id, revision, defaultState, carriers, models, defaults, placementItem, behavior, description, List.of());
        }

        public Definition {
            Objects.requireNonNull(id);
            carriers = Map.copyOf(carriers);
            models = Map.copyOf(models);
            defaults = Map.copyOf(defaults);
            nativeStateGroups = nativeStateGroups.stream().map(Set::copyOf).toList();
            Objects.requireNonNull(placementItem);
            Objects.requireNonNull(behavior);
            Objects.requireNonNull(description);
            if (revision < 1 || carriers.isEmpty() || carriers.size() > 128 || !carriers.containsKey(defaultState))
                throw new IllegalArgumentException("Invalid block definition");
            carriers.forEach((state, carrier) -> {
                if (!state.matches("[a-z0-9_]{1,48}") || carrier.isEmpty() || carrier.length() > 512
                        || carrier.indexOf('\n') >= 0 || carrier.indexOf('\r') >= 0)
                    throw new IllegalArgumentException("Invalid block state or carrier");
            });
            if (!carriers.keySet().containsAll(models.keySet()) || defaults.size() > 32)
                throw new IllegalArgumentException("Invalid block model state or property count");
            var automatic = new HashSet<String>();
            for (var group : nativeStateGroups) {
                if (group.size() < 2 || !carriers.keySet().containsAll(group) || group.stream().anyMatch(automatic::contains))
                    throw new IllegalArgumentException("Native state groups require distinct declared states");
                automatic.addAll(group);
            }
            defaults.keySet().forEach(Visuals::key);
        }
    }

    record Instance(Position position, ActionId type, String state, long revision, Map<String, Value> properties) {
        public Instance(Position position, ActionId type, String state, long revision) {
            this(position, type, state, revision, Map.of());
        }

        public Instance { properties = Map.copyOf(properties); }
    }

    /** Selects a declared state after a patch. The argument reflects the current state and merged properties. */
    @FunctionalInterface
    interface StateSelector {
        String select(Instance candidate);
    }

    enum Action { BREAK, INTERACT, EXPLOSION }

    record Interaction(Instance block, Action action, UUID player) {}

    @FunctionalInterface
    interface Policy {
        /** Runs on the server thread before the native action. An exception denies it. */
        boolean allow(Interaction interaction);
    }

    enum EventKind {
        PLACE, BREAK_START, BREAK, INTERACT, STATE_CHANGE, PROJECTILE_HIT,
        ENVIRONMENT, EXPLOSION, CHUNK_LOAD, CHUNK_UNLOAD, REMOVE,
        /** Observes a declared transition already applied by native world updates. */
        NATIVE_STATE_CHANGE,
        /** Native fading, burning, formation or an entity replaces the block. The owner can veto the replacement. */
        NATIVE_REPLACEMENT
    }

    /**
     * Current block snapshot, or the proposed new block for placement. State changes also carry
     * the resulting instance. Actor is a player, attacker, or projectile when available.
     */
    record BlockEvent(EventKind kind, Instance block, Optional<Instance> after, Optional<UUID> actor,
                      Optional<Position> source, Optional<Hit> hit) {
        public BlockEvent(EventKind kind, Instance block, Optional<Instance> after, Optional<UUID> actor,
                          Optional<Position> source) {
            this(kind, block, after, actor, source, Optional.empty());
        }

        public BlockEvent {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(block);
            Objects.requireNonNull(after);
            Objects.requireNonNull(actor);
            Objects.requireNonNull(source);
            Objects.requireNonNull(hit);
        }
    }

    /** Owner-thread callbacks scoped to a registered block definition. */
    interface Lifecycle {
        /** Veto a proposed operation before it changes the block. Chunk and native state changes are observations. */
        default boolean allow(BlockEvent event) { return true; }

        /** Observe committed block edits and the admission of non-mutating native interactions. */
        default void observed(BlockEvent event) {}
    }

    /** Opens the scope of an enabled server plugin. Calls are confined to the Bridge owner thread. */
    Owner owner(String pluginName);

    Optional<Instance> block(Position position);

    /**
     * Thread-safe guard for a possible saved carrier. This does not read or load chunks.
     * Unknown or unindexed chunks are protected until the owner has checked their contents.
     */
    default boolean hasStoredCarrier(Position position) { return true; }

    Collection<Definition> definitions();

    interface Owner extends Subscription {
        void register(Definition definition, Policy policy);
        default void register(Definition definition, Policy policy, StateSelector selector) {
            throw new UnsupportedOperationException("Block properties are unavailable");
        }
        default void register(Definition definition, Policy policy, StateSelector selector, Lifecycle lifecycle) {
            throw new UnsupportedOperationException("Block lifecycle callbacks are unavailable");
        }
        Optional<Instance> place(Position position, ActionId type);

        /** Applies the current carrier, including when reapplying a saved state after a definition change. */
        Optional<Instance> setState(Position position, long expectedRevision, String state);
        /** Overrides rendering for a loaded owned block. An empty value restores its state model. */
        default boolean projectModel(Position position, long expectedRevision, Optional<Model> model) {
            return false;
        }
        /** Loaded positions of the requested owned types. The caller must revalidate before use. */
        default Collection<Position> loadedPositions(Set<ActionId> types) { return List.of(); }
        default Optional<Instance> update(Position position, long expectedRevision, Map<String, Value> patch) {
            return Optional.empty();
        }
        boolean remove(Position position, long expectedRevision);
    }
}
