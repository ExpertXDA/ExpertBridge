package dev.expertbridge.core;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import java.io.*;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Protected physics frames, independently negotiated from the existing visual protocol. */
public final class PhysicsWire {
    public static final int MAX_BYTES = 16_512;
    public static final int CHUNK_BYTES = 16_384;
    public static final int MAX_OBJECTS = 256;
    public static final String NONE = "0".repeat(64);
    private static final HexFormat HEX = HexFormat.of();

    private PhysicsWire() {}

    public sealed interface Message permits Features, ModuleChunk, Prepared, Checkpoint, Stop, Batch, NeedFull, DeltaSupport, CompactBatch { long epoch(); }
    public sealed interface Checkpoint extends Message permits State, Delta {
        UUID id();
        long generation();
        long tick();
    }
    public record Features(long epoch, int abi) implements Message {}
    public record DeltaSupport(long epoch) implements Message {}
    public record ModuleChunk(long epoch, String hash, int total, int index, byte[] payload) implements Message {
        public ModuleChunk {
            if (total <= 0 || total > PhysicsAbi.MAX_MODULE_BYTES || index < 0 || index >= (total + CHUNK_BYTES - 1) / CHUNK_BYTES
                    || payload.length != Math.min(CHUNK_BYTES, total - index * CHUNK_BYTES)) throw invalid();
        }
    }
    public record Prepared(long epoch, String hash, boolean accepted) implements Message {}
    /** Spawn and checkpoint both contain the exact full authoritative state. Only Spawn sends identity/parameters. */
    public record State(long epoch, UUID id, long generation, long tick, Physics.ObjectSpec spawn,
                        String module, Physics.Control control, PhysicsAbi.Output output) implements Checkpoint {
        public State {
            if (generation <= 0 || tick < 0) throw invalid();
        }
    }
    /** A bounded patch over the last full logical checkpoint, identified by its exact simulation tick. */
    public record Delta(long epoch, UUID id, long generation, long tick, long baseTick, int size, byte[] patch) implements Checkpoint {
        public Delta {
            if (generation <= 0 || baseTick < 0 || tick <= baseTick || size < 9 || size > MAX_BYTES
                    || patch.length < 5 || patch.length >= size) throw invalid();
            patch = patch.clone();
        }
        @Override public byte[] patch() { return patch.clone(); }
    }
    public record Stop(long epoch, UUID id, long generation, long tick) implements Message {}
    public record NeedFull(long epoch, UUID id, long generation) implements Message {}
    public record Batch(long epoch, List<State> states) implements Message {
        public Batch {
            states = List.copyOf(states);
            if (states.isEmpty() || states.size() > 64 || states.stream().anyMatch(state -> state.epoch() != epoch)) throw invalid();
        }
    }
    public record CompactBatch(long epoch, List<Checkpoint> states) implements Message {
        public CompactBatch {
            states = List.copyOf(states);
            if (states.isEmpty() || states.size() > 64 || states.stream().anyMatch(state -> state.epoch() != epoch)) throw invalid();
        }
    }

    static Delta compact(State previous, State next) {
        if (next.spawn() != null || previous.epoch() != next.epoch() || !previous.id().equals(next.id())
                || previous.generation() != next.generation() || previous.tick() >= next.tick()) return null;
        byte[] base = checkpointBytes(previous), newest = encode(next);
        if (base.length != newest.length) return null;
        try {
            var bytes = new ByteArrayOutputStream();
            var patch = new DataOutputStream(bytes);
            int cursor = 0, spans = 0;
            while (cursor < newest.length) {
                if (base[cursor] == newest[cursor]) {
                    cursor++;
                    continue;
                }
                int start = cursor++;
                int end = cursor;
                while (cursor < newest.length && cursor - end < 4) {
                    if (base[cursor] != newest[cursor]) end = cursor + 1;
                    cursor++;
                }
                if (++spans > 64) return null;
                patch.writeShort(start);
                patch.writeShort(end - start);
                patch.write(newest, start, end - start);
            }
            // Compare complete wire bytes, including the delta's identity and base tick.
            if (bytes.size() + 53 >= newest.length) return null;
            return new Delta(next.epoch(), next.id(), next.generation(), next.tick(), previous.tick(), newest.length, bytes.toByteArray());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static State apply(State baseline, Delta delta) {
        if (baseline.epoch() != delta.epoch() || !baseline.id().equals(delta.id())
                || baseline.generation() != delta.generation() || baseline.tick() != delta.baseTick()) throw invalid();
        byte[] frame = checkpointBytes(baseline);
        if (frame.length != delta.size()) throw invalid();
        try (var changes = new DataInputStream(new ByteArrayInputStream(delta.patch))) {
            int lastEnd = 0, spans = 0;
            while (changes.available() > 0) {
                int start = changes.readUnsignedShort(), size = changes.readUnsignedShort();
                if (++spans > 64 || size == 0 || start < lastEnd || start + size > frame.length) throw invalid();
                changes.readFully(frame, start, size);
                lastEnd = start + size;
            }
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid checkpoint delta body", failure);
        }
        if (!(decode(frame) instanceof State state) || state.spawn() != null || state.epoch() != delta.epoch()
                || !state.id().equals(delta.id()) || state.generation() != delta.generation() || state.tick() != delta.tick()) throw invalid();
        return state;
    }

    private static byte[] checkpointBytes(State state) {
        if (state.spawn() == null) return encode(state);
        return encode(new State(state.epoch(), state.id(), state.generation(), state.tick(), null, NONE,
                state.control(), state.output()));
    }

    public static byte[] encode(Message message) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeLong(message.epoch());
            switch (message) {
                case Features feature -> { out.writeByte(0); out.writeInt(feature.abi()); }
                case ModuleChunk chunk -> {
                    out.writeByte(1); putHash(out, chunk.hash()); out.writeInt(chunk.total()); out.writeShort(chunk.index());
                    out.write(chunk.payload());
                }
                case Prepared prepared -> {
                    out.writeByte(2); putHash(out, prepared.hash()); out.writeBoolean(prepared.accepted());
                }
                case State state -> {
                    out.writeByte(3); uuid(out, state.id()); out.writeLong(state.generation()); out.writeLong(state.tick());
                    out.writeBoolean(state.spawn() != null);
                    if (state.spawn() != null) {
                        putHash(out, state.module()); out.writeUTF(state.spawn().dimension());
                        out.writeBoolean(state.spawn().clientPrediction()); bytes(out, state.spawn().parameters());
                    }
                    var control = state.control();
                    out.writeInt(control.stepMicros()); out.writeDouble(control.timeScale()); out.writeLong(control.worldRevision());
                    out.writeLong(control.gameplayMicros()); out.writeBoolean(control.predict()); bytes(out, control.events());
                    var value = state.output();
                    out.writeInt(value.stateSchema()); out.writeLong(value.seed());
                    vector(out, value.position()); vector(out, value.velocity()); rotation(out, value.rotation());
                    bytes(out, value.state());
                }
                case Stop stop -> { out.writeByte(4); uuid(out, stop.id()); out.writeLong(stop.generation()); out.writeLong(stop.tick()); }
                case Batch batch -> {
                    out.writeByte(5); out.writeByte(batch.states().size());
                    for (State state : batch.states()) bytes(out, encode(state));
                }
                case NeedFull request -> { out.writeByte(6); uuid(out, request.id()); out.writeLong(request.generation()); }
                case DeltaSupport ignored -> out.writeByte(7);
                case Delta delta -> {
                    out.writeByte(8); uuid(out, delta.id()); out.writeLong(delta.generation()); out.writeLong(delta.tick());
                    out.writeLong(delta.baseTick()); out.writeShort(delta.size()); bytes(out, delta.patch);
                }
                case CompactBatch batch -> {
                    out.writeByte(9); out.writeByte(batch.states().size());
                    for (Checkpoint state : batch.states()) bytes(out, encode(state));
                }
            }
            if (bytes.size() > MAX_BYTES) throw invalid();
            return bytes.toByteArray();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static Message decode(byte[] payload) {
        if (payload.length < 9 || payload.length > MAX_BYTES) throw invalid();
        try {
            var in = new DataInputStream(new ByteArrayInputStream(payload));
            long epoch = in.readLong();
            Message message = switch (in.readUnsignedByte()) {
                case 0 -> new Features(epoch, in.readInt());
                case 1 -> new ModuleChunk(epoch, getHash(in), in.readInt(), in.readUnsignedShort(), in.readAllBytes());
                case 2 -> new Prepared(epoch, getHash(in), in.readBoolean());
                case 3 -> state(in, epoch);
                case 4 -> new Stop(epoch, uuid(in), in.readLong(), in.readLong());
                case 5 -> batch(in, epoch);
                case 6 -> new NeedFull(epoch, uuid(in), in.readLong());
                case 7 -> new DeltaSupport(epoch);
                case 8 -> new Delta(epoch, uuid(in), in.readLong(), in.readLong(), in.readLong(), in.readUnsignedShort(), bytes(in, MAX_BYTES));
                case 9 -> compactBatch(in, epoch);
                default -> throw invalid();
            };
            if (in.available() != 0 || epoch <= 0) throw invalid();
            return message;
        } catch (IOException failure) {
            throw new IllegalArgumentException("Truncated physics frame", failure);
        }
    }

    private static CompactBatch compactBatch(DataInputStream in, long epoch) throws IOException {
        int size = in.readUnsignedByte();
        if (size == 0 || size > 64) throw invalid();
        var frames = new java.util.ArrayList<Checkpoint>(size);
        for (int i = 0; i < size; i++) {
            byte[] data = bytes(in, MAX_BYTES);
            if (data.length < 9 || data[8] != 3 && data[8] != 8 || !(decode(data) instanceof Checkpoint state)) throw invalid();
            frames.add(state);
        }
        return new CompactBatch(epoch, frames);
    }

    private static Batch batch(DataInputStream in, long epoch) throws IOException {
        int size = in.readUnsignedByte();
        if (size == 0 || size > 64) throw invalid();
        var states = new java.util.ArrayList<State>(size);
        for (int i = 0; i < size; i++) {
            byte[] data = bytes(in, MAX_BYTES);
            if (data.length < 9 || data[8] != 3 || !(decode(data) instanceof State state)) throw invalid();
            states.add(state);
        }
        return new Batch(epoch, states);
    }

    private static State state(DataInputStream in, long epoch) throws IOException {
        UUID id = uuid(in);
        long generation = in.readLong(), tick = in.readLong();
        boolean spawn = in.readBoolean();
        String module = spawn ? getHash(in) : NONE, dimension = spawn ? in.readUTF() : null;
        boolean predict = spawn && in.readBoolean();
        byte[] parameters = spawn ? bytes(in, PhysicsAbi.MAX_PARAMETER_BYTES) : null;
        int step = in.readInt();
        double scale = in.readDouble();
        long world = in.readLong(), game = in.readLong();
        boolean repeatable = in.readBoolean();
        var control = new Physics.Control(step, scale, world, game, bytes(in, PhysicsAbi.MAX_INPUT_EVENTS_BYTES), repeatable);
        int schema = in.readInt();
        long seed = in.readLong();
        var value = new PhysicsAbi.Output(schema, seed, vector(in), vector(in), rotation(in),
                bytes(in, PhysicsAbi.MAX_STATE_BYTES), List.of());
        var spec = spawn ? new Physics.ObjectSpec(id, generation, dimension, schema, seed, value.position(), value.velocity(), value.rotation(), parameters, predict) : null;
        return new State(epoch, id, generation, tick, spec, module, control, value);
    }

    private static void bytes(DataOutputStream out, byte[] data) throws IOException { out.writeShort(data.length); out.write(data); }
    private static byte[] bytes(DataInputStream in, int max) throws IOException {
        int length = in.readUnsignedShort();
        if (length > max || length > in.available()) throw invalid();
        return in.readNBytes(length);
    }
    private static void uuid(DataOutputStream out, UUID id) throws IOException { out.writeLong(id.getMostSignificantBits()); out.writeLong(id.getLeastSignificantBits()); }
    private static UUID uuid(DataInputStream in) throws IOException { return new UUID(in.readLong(), in.readLong()); }
    private static void vector(DataOutputStream out, Visuals.Vec vector) throws IOException { out.writeDouble(vector.x()); out.writeDouble(vector.y()); out.writeDouble(vector.z()); }
    private static Visuals.Vec vector(DataInputStream in) throws IOException { return new Visuals.Vec(in.readDouble(), in.readDouble(), in.readDouble()); }
    private static void rotation(DataOutputStream out, Visuals.Rotation q) throws IOException { out.writeFloat(q.x()); out.writeFloat(q.y()); out.writeFloat(q.z()); out.writeFloat(q.w()); }
    private static Visuals.Rotation rotation(DataInputStream in) throws IOException { return new Visuals.Rotation(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat()); }
    private static void putHash(DataOutputStream out, String hash) throws IOException {
        byte[] bytes = HEX.parseHex(hash);
        if (bytes.length != 32) throw invalid();
        out.write(bytes);
    }
    private static String getHash(DataInputStream in) throws IOException {
        if (in.available() < 32) throw invalid();
        return HEX.formatHex(in.readNBytes(32));
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid physics wire frame"); }
}
