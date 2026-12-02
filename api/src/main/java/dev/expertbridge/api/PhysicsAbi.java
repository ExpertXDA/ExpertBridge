package dev.expertbridge.api;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.UUID;

/** Physics ABI v1. Positions are double-precision blocks, time intervals are microseconds. */
public final class PhysicsAbi {
    public static final int VERSION = 1;
    public static final int MAX_MODULE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_STATE_BYTES = 4096;
    public static final int MAX_PARAMETER_BYTES = 2048;
    public static final int MAX_INPUT_EVENTS_BYTES = 4096;
    public static final int MAX_OUTPUT_EVENTS = 64;
    public static final int INPUT_HEADER = 160;
    public static final int OUTPUT_HEADER = 96;
    public static final int EVENT_BYTES = 16;
    public static final int MAX_INPUT_BYTES = INPUT_HEADER + MAX_STATE_BYTES + MAX_PARAMETER_BYTES + MAX_INPUT_EVENTS_BYTES;
    public static final int MAX_OUTPUT_BYTES = OUTPUT_HEADER + MAX_STATE_BYTES + EVENT_BYTES * MAX_OUTPUT_EVENTS;
    public static final int NOMINAL_STEP_MICROS = 50_000;

    private PhysicsAbi() {}

    public record Input(UUID id, long generation, long tick, int stepMicros, int stateSchema,
                        long seed, long worldRevision, long gameplayMicros, double timeScale,
                        Visuals.Vec position, Visuals.Vec velocity, Visuals.Rotation rotation,
                        byte[] state, byte[] parameters, byte[] inputEvents) {
        public Input {
            Objects.requireNonNull(id);
            Objects.requireNonNull(position);
            Objects.requireNonNull(velocity);
            Objects.requireNonNull(rotation);
            if (generation <= 0 || tick < 0 || stepMicros < 0 || stepMicros > 500_000 || stateSchema < 1
                    || worldRevision < 0 || gameplayMicros < 0 || !Double.isFinite(timeScale) || timeScale < 0 || timeScale > 32) {
                throw new IllegalArgumentException("Physics input bounds");
            }
            state = copyBounded(state, MAX_STATE_BYTES);
            parameters = copyBounded(parameters, MAX_PARAMETER_BYTES);
            inputEvents = copyBounded(inputEvents, MAX_INPUT_EVENTS_BYTES);
        }

        @Override public byte[] state() { return state.clone(); }
        @Override public byte[] parameters() { return parameters.clone(); }
        @Override public byte[] inputEvents() { return inputEvents.clone(); }

        public byte[] encode() {
            return ByteBuffer.allocate(INPUT_HEADER + state.length + parameters.length + inputEvents.length)
                    .order(ByteOrder.LITTLE_ENDIAN).putInt(VERSION).putInt(stateSchema).putLong(id.getMostSignificantBits())
                    .putLong(id.getLeastSignificantBits()).putLong(generation).putLong(tick).putInt(stepMicros)
                    .putInt(state.length).putInt(parameters.length).putInt(inputEvents.length).putLong(seed)
                    .putLong(worldRevision).putLong(gameplayMicros).putDouble(timeScale)
                    .putDouble(position.x()).putDouble(position.y()).putDouble(position.z())
                    .putDouble(velocity.x()).putDouble(velocity.y()).putDouble(velocity.z())
                    .putFloat(rotation.x()).putFloat(rotation.y()).putFloat(rotation.z()).putFloat(rotation.w())
                    .putLong(0)
                    .put(state).put(parameters).put(inputEvents).array();
        }
    }

    public record Proposal(int type, int ordinal, long value) {
        public Proposal {
            if (type <= 0 || ordinal < 0 || ordinal >= MAX_OUTPUT_EVENTS) throw new IllegalArgumentException("Physics proposal");
        }
    }

    public record Output(int stateSchema, long seed, Visuals.Vec position, Visuals.Vec velocity,
                         Visuals.Rotation rotation, byte[] state, java.util.List<Proposal> proposals) {
        public Output {
            Objects.requireNonNull(position);
            Objects.requireNonNull(velocity);
            Objects.requireNonNull(rotation);
            if (stateSchema < 1) throw new IllegalArgumentException("Physics state schema");
            state = copyBounded(state, MAX_STATE_BYTES);
            proposals = java.util.List.copyOf(proposals);
            if (proposals.size() > MAX_OUTPUT_EVENTS) throw new IllegalArgumentException("Physics proposal count");
            for (int i = 0; i < proposals.size(); i++) {
                if (proposals.get(i).ordinal() != i) throw new IllegalArgumentException("Unordered physics proposals");
            }
        }

        @Override public byte[] state() { return state.clone(); }

        public static Output decode(byte[] contents, int expectedSchema) {
            if (contents.length < OUTPUT_HEADER || contents.length > MAX_OUTPUT_BYTES) throw new IllegalArgumentException("Physics output size");
            ByteBuffer read = ByteBuffer.wrap(contents).order(ByteOrder.LITTLE_ENDIAN);
            if (read.getInt() != VERSION || read.getInt() != expectedSchema) throw new IllegalArgumentException("Physics output ABI");
            int stateLength = read.getInt();
            int count = read.getInt();
            if (stateLength < 0 || stateLength > MAX_STATE_BYTES || count < 0 || count > MAX_OUTPUT_EVENTS
                    || contents.length != OUTPUT_HEADER + stateLength + count * EVENT_BYTES) {
                throw new IllegalArgumentException("Physics output layout");
            }
            long seed = read.getLong();
            Visuals.Vec position = readVector(read), velocity = readVector(read);
            var rotation = new Visuals.Rotation(zero(read.getFloat()), zero(read.getFloat()), zero(read.getFloat()), zero(read.getFloat()));
            if (read.getLong() != 0) throw new IllegalArgumentException("Physics reserved output bits");
            byte[] state = new byte[stateLength];
            read.get(state);
            var proposals = new java.util.ArrayList<Proposal>(count);
            for (int i = 0; i < count; i++) proposals.add(new Proposal(read.getInt(), read.getInt(), read.getLong()));
            return new Output(expectedSchema, seed, position, velocity, rotation, state, proposals);
        }
    }

    private static double zero(double value) { return value == 0 ? 0 : value; }
    private static float zero(float value) { return value == 0 ? 0 : value; }

    private static Visuals.Vec readVector(ByteBuffer read) {
        return new Visuals.Vec(zero(read.getDouble()), zero(read.getDouble()), zero(read.getDouble()));
    }

    private static byte[] copyBounded(byte[] value, int limit) {
        if (value.length > limit) throw new IllegalArgumentException("Physics buffer budget");
        return value.clone();
    }
}
