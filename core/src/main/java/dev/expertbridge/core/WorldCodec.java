package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Append-only, allowlisted values. Native options remain opaque to the platform-independent core. */
public final class WorldCodec {
    private WorldCodec() {}
    private static final List<Class<?>> RECORDS = List.of(
            ActionId.class, Visuals.Vec.class, Visuals.Rotation.class, Visuals.Attachment.class,
            Term.class, Expr.class, Point.class, Quaternion.class, Pose.class,
            Particle.class, DisplayTemplate.class, Display.class, Frame.class,
            ParticleEmitter.class, DisplayEmitter.class, LineEmitter.class, Program.class, State.class,
            PeerPoseProgram.Output.class, PeerPoseProgram.class, PeerPoseProgram.Pair.class,PeerPoseProgram.ArmReference.class,PeerPoseProgram.ArmLink.class,PeerPoseProgram.ArmGoal.class,PeerPoseProgram.Advanced.class,PeerRootProgram.class,PeerPoseProgram.Rooted.class);
    private static final List<Class<? extends Enum<?>>> ENUMS = List.of(
            DisplayKind.class, Clock.class, Op.class, Visuals.Target.class, Visuals.Bone.class, PeerPoseProgram.Signal.class,PeerPoseProgram.Side.class,PeerRootProgram.Signal.class);
    private record RecordSchema(Method[] accessors, Constructor<?> constructor) {
        static RecordSchema of(Class<?> type) {
            var fields = type.getRecordComponents();
            var accessors = new Method[fields.length];
            var signature = new Class<?>[fields.length];
            for (int n = 0; n < fields.length; n++) {
                accessors[n] = fields[n].getAccessor();
                signature[n] = fields[n].getType();
            }
            try { return new RecordSchema(accessors, type.getConstructor(signature)); }
            catch (NoSuchMethodException invalid) { throw new IllegalStateException("Invalid world schema", invalid); }
        }
    }
    private static final List<RecordSchema> SCHEMAS = RECORDS.stream().map(RecordSchema::of).toList();
    private static final List<Enum<?>[]> ENUM_VALUES = ENUMS.stream().<Enum<?>[]>map(Class::getEnumConstants).toList();
    private static final Object[] NO_ARGUMENTS = new Object[0];

    public static byte[] encode(Object value) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(WorldVisuals.VERSION);
            write(out, value, 0);
            out.flush();
            if (bytes.size() > WorldVisuals.MAX_FRAME_BYTES) throw new IllegalArgumentException("World frame byte limit");
            return bytes.toByteArray();
        } catch (IOException | ReflectiveOperationException error) {
            throw new IllegalArgumentException("World value encode", error);
        }
    }

    public static Object decode(byte[] bytes) {
        if (bytes.length < 2 || bytes.length > WorldVisuals.MAX_FRAME_BYTES)
            throw new IllegalArgumentException("World frame byte limit");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readUnsignedByte() != WorldVisuals.VERSION) throw new IllegalArgumentException("World schema");
            int[] budget = {250_000};
            Object value = read(in, 0, budget);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing world bytes");
            return value;
        } catch (IOException | ReflectiveOperationException | RuntimeException error) {
            throw new IllegalArgumentException("World value decode", error);
        }
    }

    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static void write(DataOutputStream out, Object value, int depth)
            throws IOException, ReflectiveOperationException {
        if (depth > 32) throw new IllegalArgumentException("World value depth");
        if (value == null) { out.writeByte(0); return; }
        if (value instanceof Integer n) { out.writeByte(1); out.writeInt(n); }
        else if (value instanceof Long n) { out.writeByte(2); out.writeLong(n); }
        else if (value instanceof Double n) { out.writeByte(3); out.writeDouble(n); }
        else if (value instanceof Float n) { out.writeByte(4); out.writeFloat(n); }
        else if (value instanceof Boolean n) { out.writeByte(5); out.writeBoolean(n); }
        else if (value instanceof String s) {
            byte[] data = s.getBytes(StandardCharsets.UTF_8);
            if (data.length > 1024) throw new IllegalArgumentException("World string limit");
            out.writeByte(6); out.writeShort(data.length); out.write(data);
        } else if (value instanceof UUID id) {
            out.writeByte(7); out.writeLong(id.getMostSignificantBits()); out.writeLong(id.getLeastSignificantBits());
        } else if (value instanceof byte[] data) {
            if (data.length > 65_536) throw new IllegalArgumentException("Native data limit");
            out.writeByte(8); out.writeInt(data.length); out.write(data);
        } else if (value instanceof List<?> rows) {
            if (rows.size() > WorldVisuals.MAX_OPERATIONS) throw new IllegalArgumentException("World collection limit");
            out.writeByte(9); out.writeShort(rows.size());
            for (Object row : rows) write(out, row, depth + 1);
        } else if (value instanceof Enum<?> e) {
            int type = ENUMS.indexOf(e.getDeclaringClass());
            if (type < 0) throw new IllegalArgumentException("Unknown world enum");
            out.writeByte(10); out.writeByte(type); out.writeByte(e.ordinal());
        } else {
            int type = RECORDS.indexOf(value.getClass());
            if (type < 0) throw new IllegalArgumentException("Unknown world record");
            out.writeByte(11); out.writeByte(type);
            for (Method accessor : SCHEMAS.get(type).accessors())
                write(out, accessor.invoke(value, NO_ARGUMENTS), depth + 1);
        }
    }

    private static Object read(DataInputStream in, int depth, int[] budget)
            throws IOException, ReflectiveOperationException {
        if (depth > 32 || --budget[0] < 0) throw new IllegalArgumentException("World decode work limit");
        return switch (in.readUnsignedByte()) {
            case 0 -> null;
            case 1 -> in.readInt();
            case 2 -> in.readLong();
            case 3 -> in.readDouble();
            case 4 -> in.readFloat();
            case 5 -> in.readBoolean();
            case 6 -> {
                int size = in.readUnsignedShort();
                if (size > 1024 || size > in.available()) throw new IllegalArgumentException("World string limit");
                byte[] value = in.readNBytes(size);
                yield new String(value, StandardCharsets.UTF_8);
            }
            case 7 -> new UUID(in.readLong(), in.readLong());
            case 8 -> {
                int size = in.readInt();
                if (size < 0 || size > 65_536 || size > in.available()) throw new IllegalArgumentException("Native data limit");
                yield in.readNBytes(size);
            }
            case 9 -> {
                int size = in.readUnsignedShort();
                if (size > WorldVisuals.MAX_OPERATIONS || size > in.available()) throw new IllegalArgumentException("World collection limit");
                List<Object> values = new ArrayList<>(size);
                for (int n = 0; n < size; n++) values.add(read(in, depth + 1, budget));
                yield List.copyOf(values);
            }
            case 10 -> {
                int type = in.readUnsignedByte(), ordinal = in.readUnsignedByte();
                if (type >= ENUM_VALUES.size() || ordinal >= ENUM_VALUES.get(type).length)
                    throw new IllegalArgumentException("World enum index");
                yield ENUM_VALUES.get(type)[ordinal];
            }
            case 11 -> {
                int type = in.readUnsignedByte();
                if (type >= RECORDS.size()) throw new IllegalArgumentException("World record index");
                var schema = SCHEMAS.get(type);
                Object[] values = new Object[schema.accessors().length];
                for (int n = 0; n < values.length; n++) values[n] = read(in, depth + 1, budget);
                try { yield schema.constructor().newInstance(values); }
                catch (InvocationTargetException invalid) { throw new IllegalArgumentException("Invalid world value", invalid.getCause()); }
            }
            default -> throw new IllegalArgumentException("World value type");
        };
    }
}
