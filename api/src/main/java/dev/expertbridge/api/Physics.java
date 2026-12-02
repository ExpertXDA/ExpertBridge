package dev.expertbridge.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Fixed-step owner API. Only the server invokes the adapter and publishes its accepted results. */
public interface Physics {
    String CAPABILITY = "physics.wasm.v1";

    enum End { STOPPED, OWNER_CLOSED, MODULE_FAULT, BUDGET_OVERLOAD, ADAPTER_FAULT }
    enum QueryStatus { MISS, HIT, UNKNOWN }

    record QueryResult(QueryStatus status, double fraction, Visuals.Vec normal, UUID target) {
        public QueryResult {
            Objects.requireNonNull(status);
            Objects.requireNonNull(normal);
            if (!Double.isFinite(fraction) || fraction < 0 || fraction > 1 || Math.abs(normal.x()) > 1
                    || Math.abs(normal.y()) > 1 || Math.abs(normal.z()) > 1) throw new IllegalArgumentException("Query result bounds");
        }

        public static QueryResult unknown() { return new QueryResult(QueryStatus.UNKNOWN, 1, Visuals.Vec.ZERO, null); }
    }

    @FunctionalInterface
    interface Scene {
        QueryResult query(int kind, Visuals.Vec start, Visuals.Vec end);
    }

    /** Immutable module handle. A handle belongs to a single owner registration. */
    interface Kernel { String sha256(); }

    interface Owner extends AutoCloseable {
        Kernel register(byte[] wasm);
        boolean prepare(Kernel kernel, UUID viewer);
        /** Run one guest step for an existing authoritative consumer tick loop. */
        PhysicsAbi.Output evaluate(Kernel kernel, PhysicsAbi.Input input, Scene scene);
        /** Publish state already accepted by an existing authoritative consumer tick loop. */
        boolean publish(Kernel kernel, ObjectSpec object, Control nextControl, PhysicsAbi.Output state, Set<UUID> viewers);
        boolean start(Kernel kernel, ObjectSpec object, Authority authority);
        void stop(UUID id);
        @Override void close();
    }

    /** ID is also the existing Visuals instance ID. Generation must advance when the ID is reused. */
    record ObjectSpec(UUID id, long generation, String dimension, int stateSchema, long seed,
                      Visuals.Vec position, Visuals.Vec velocity, Visuals.Rotation rotation, byte[] parameters,
                      boolean clientPrediction) {
        public ObjectSpec {
            Objects.requireNonNull(id);
            Objects.requireNonNull(position);
            Objects.requireNonNull(velocity);
            Objects.requireNonNull(rotation);
            Visuals.resource(dimension);
            if (generation <= 0 || stateSchema < 1 || parameters.length > PhysicsAbi.MAX_PARAMETER_BYTES) throw new IllegalArgumentException("Physics object bounds");
            parameters = parameters.clone();
        }
        @Override public byte[] parameters() { return parameters.clone(); }
    }

    /** Per-step authoritative controls. Only explicitly reproducible controls may be predicted. */
    record Control(int stepMicros, double timeScale, long worldRevision, long gameplayMicros, byte[] events, boolean predict) {
        public Control {
            if (stepMicros < 0 || stepMicros > 500_000 || !Double.isFinite(timeScale) || timeScale < 0 || timeScale > 32
                    || worldRevision < 0 || gameplayMicros < 0 || events.length > PhysicsAbi.MAX_INPUT_EVENTS_BYTES) {
                throw new IllegalArgumentException("Physics controls");
            }
            events = events.clone();
        }
        @Override public byte[] events() { return events.clone(); }
    }

    interface Authority {
        Control controls(long tick, PhysicsAbi.Output previous);
        Scene scene(long tick);
        Set<UUID> viewers();
        /** Verify proposals and apply game consequences on the server. Returns the canonical outcome. */
        PhysicsAbi.Output accept(long tick, PhysicsAbi.Output proposed);
        default void stopped(End reason) { }
    }

    Owner owner(String namespace);
    boolean supported(UUID viewer);
    boolean ready(UUID viewer, UUID object);
    default java.util.Map<String, Long> diagnostics() { return java.util.Map.of(); }

    static PhysicsAbi.Input input(ObjectSpec object, long tick, PhysicsAbi.Output state, Control control) {
        return new PhysicsAbi.Input(object.id(), object.generation(), tick, control.stepMicros(), object.stateSchema(), state.seed(),
                control.worldRevision(), control.gameplayMicros(), control.timeScale(), state.position(), state.velocity(), state.rotation(),
                state.state(), object.parameters(), control.events());
    }
}
