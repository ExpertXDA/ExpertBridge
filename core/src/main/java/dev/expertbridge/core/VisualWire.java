package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Fixed-schema visual protocol. The wire never carries a Java class name or executable content. */
public final class VisualWire {
    private record Component(Type type, java.lang.reflect.Method accessor) {}
    private record Schema(Component[] components, java.lang.reflect.Constructor<?> constructor) {}
    private static final ClassValue<Schema> SCHEMAS = new ClassValue<>() {
        @Override protected Schema computeValue(Class<?> type) {
            var records = type.getRecordComponents();
            var components = new Component[records.length];
            var signature = new Class<?>[records.length];
            for (int i = 0; i < records.length; i++) {
                components[i] = new Component(records[i].getGenericType(), records[i].getAccessor());
                signature[i] = records[i].getType();
            }
            try { return new Schema(components, type.getConstructor(signature)); }
            catch (NoSuchMethodException e) { throw new IllegalStateException("Invalid visual schema", e); }
        }
    };
    private VisualWire() {}

    static final int TIMED_TRACK_TEMPLATE_LIMIT = 256;

    public sealed interface Operation
            permits Define,
                    Put,
                    Remove,
                    Animate,
                    Clear,
                    Heartbeat,
                    Nodes,
                    Mask,
                    MeshChunk,
                    MeshReference,
                    ResourceChunk,
                    ResourceReference,
                    ResourceRelease,
                    AudioPlay,
                    Pose,
                    TimedAnimate,
                    TimedTrackTemplate,
                    TimedTrackReference,
                    CueEvent,
                    CueBatch,
                    Prepare,
                    Unprepare,
                    ForgetAsset,
                    ForgetMesh,
                    SurfaceMotion,
                    Lease,
                    Present,
                    MaterialState,
                    TintState,
                    TransformUpdate {}

    public record Lease(List<UUID> instances, int timeoutMillis) implements Operation {
        public Lease {
            instances = List.copyOf(instances);
            if (instances.isEmpty() || instances.size() > 256
                    || instances.stream().distinct().count() != instances.size()
                    || timeoutMillis < 1000 || timeoutMillis > 30_000)
                throw new IllegalArgumentException("Visual lease limits");
        }
    }

    public record TintState(Tint tint) implements Operation {
        public TintState { Objects.requireNonNull(tint); }
    }

    public record MaterialState(Material material) implements Operation {
        public MaterialState { Objects.requireNonNull(material); }
    }

    public record Present(Presentation presentation) implements Operation {}

    public record Prepare(ActionId asset, String hash, long request) implements Operation {
        public Prepare {
            Objects.requireNonNull(asset);
            AnimationWire.checkedHash(hash);
            if (request < 1) throw new IllegalArgumentException("Visual prepare request");
        }
    }

    public record Unprepare(ActionId asset, long request) implements Operation {
        public Unprepare {
            Objects.requireNonNull(asset);
            if (request < 1) throw new IllegalArgumentException("Visual prepare request");
        }
    }

    public record ForgetAsset(ActionId asset) implements Operation {
        public ForgetAsset { Objects.requireNonNull(asset); }
    }

    public record ForgetMesh(ActionId mesh) implements Operation {
        public ForgetMesh { Objects.requireNonNull(mesh); }
    }

    public record SurfaceMotion(Surface surface, long startedMillis) implements Operation {
        public SurfaceMotion {
            Objects.requireNonNull(surface);
            if (startedMillis < 0) throw new IllegalArgumentException("Surface start");
        }
    }

    public record TimedAnimate(Animation animation, long startedMillis) implements Operation {
        public TimedAnimate {
            Objects.requireNonNull(animation);
            if (startedMillis < 0) throw new IllegalArgumentException("Invalid animation start");
        }
    }

    public record TimedTrackTemplate(int slot, TimedAnimate timed) implements Operation {
        public TimedTrackTemplate {
            if (slot < 0 || slot >= TIMED_TRACK_TEMPLATE_LIMIT)
                throw new IllegalArgumentException("Invalid timed track template slot");
            Objects.requireNonNull(timed);
        }
    }

    public record TimedTrackReference(int slot, UUID instance, long startedMillis) implements Operation {
        public TimedTrackReference {
            if (slot < 0 || slot >= TIMED_TRACK_TEMPLATE_LIMIT || startedMillis < 0)
                throw new IllegalArgumentException("Invalid timed track reference");
            Objects.requireNonNull(instance);
        }
    }

    public record CueEvent(Cue cue) implements Operation {
        public CueEvent {
            Objects.requireNonNull(cue);
        }
    }

    public record CueBatch(List<Cue> cues) implements Operation {
        public CueBatch {
            cues = List.copyOf(cues);
            if (cues.size() < 2
                    || cues.size() > 16
                    || cues.stream().map(Cue::id).distinct().count() != cues.size())
                throw new IllegalArgumentException("Visual cue batch limits");
        }
    }

    public record Pose(HeldPose pose) implements Operation {}

    public record MeshChunk(
            ActionId id, String sha256, int index, int count, int totalBytes, byte[] bytes)
            implements Operation {
        public static final int CHUNK_BYTES = 16_384;

        public MeshChunk {
            Objects.requireNonNull(id);
            Visuals.resource(id.value());
            if (sha256 == null
                    || !sha256.matches("[a-f0-9]{64}")
                    || totalBytes < 1
                    || totalBytes > VisualMesh.MAX_ENCODED_BYTES
                    || count != (totalBytes + CHUNK_BYTES - 1) / CHUNK_BYTES
                    || index < 0
                    || index >= count
                    || bytes == null
                    || bytes.length != Math.min(CHUNK_BYTES, totalBytes - index * CHUNK_BYTES))
                throw new IllegalArgumentException("Invalid mesh chunk");
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object value) {
            return value instanceof MeshChunk c
                    && id.equals(c.id)
                    && sha256.equals(c.sha256)
                    && index == c.index
                    && count == c.count
                    && totalBytes == c.totalBytes
                    && Arrays.equals(bytes, c.bytes);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, sha256, index, count, totalBytes, Arrays.hashCode(bytes));
        }
    }

    public record ResourceChunk(String namespace, String sha256, int index, int count, int totalBytes,
                                int chunkBytes, byte[] bytes) implements Operation {
        public static final int LEGACY_BYTES = 16 * 1024;
        public static final int WIDE_BYTES = 30 * 1024;

        public ResourceChunk(String namespace, String sha256, int index, int count, int totalBytes, byte[] bytes) {
            this(namespace, sha256, index, count, totalBytes, LEGACY_BYTES, bytes);
        }

        public ResourceChunk {
            if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) throw new IllegalArgumentException("Namespace");
            AnimationWire.checkedHash(sha256);
            if (chunkBytes != LEGACY_BYTES && chunkBytes != WIDE_BYTES
                    || totalBytes < 1 || totalBytes > 8 * 1024 * 1024 || count != Math.ceilDiv(totalBytes, chunkBytes)
                    || index < 0 || index >= count || bytes == null || bytes.length != Math.min(chunkBytes, totalBytes - index * chunkBytes))
                throw new IllegalArgumentException("Resource chunk");
            bytes = bytes.clone();
        }

        static ResourceChunk slice(String namespace, String sha256, int index, int chunkBytes, byte[] archive) {
            int offset = index * chunkBytes;
            return new ResourceChunk(namespace, sha256, index, Math.ceilDiv(archive.length, chunkBytes), archive.length,
                    chunkBytes, Arrays.copyOfRange(archive, offset, Math.min(archive.length, offset + chunkBytes)));
        }

        public int offset() { return index * chunkBytes; }
        public int payloadBytes() { return bytes.length; }
        public void copyToArchive(byte[] archive) {
            if (archive.length != totalBytes) throw new IllegalArgumentException("Resource archive size");
            System.arraycopy(bytes, 0, archive, offset(), bytes.length);
        }

        public boolean matchesArchive(byte[] archive) {
            return archive.length == totalBytes
                    && Arrays.equals(bytes, 0, bytes.length, archive, offset(), offset() + bytes.length);
        }

        int mergeIntoArchive(byte[] archive, int written) {
            int start = offset();
            if (archive.length != totalBytes || start > written)
                throw new IllegalArgumentException("Backend resource shared chunk order");
            int overlap = Math.min(written - start, bytes.length);
            if (!Arrays.equals(bytes, 0, overlap, archive, start, start + overlap))
                throw new IllegalArgumentException("Backend resource shared chunk mismatch");
            System.arraycopy(bytes, overlap, archive, start + overlap, bytes.length - overlap);
            return Math.max(written, start + bytes.length);
        }

        @Override public byte[] bytes() { return bytes.clone(); }
    }
    public record ResourceReference(String namespace, String sha256) implements Operation {
        public ResourceReference {
            if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) throw new IllegalArgumentException("Namespace");
            AnimationWire.checkedHash(sha256);
        }
    }
    public record ResourceRelease(String namespace, String sha256) implements Operation {
        public ResourceRelease {
            if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) throw new IllegalArgumentException("Namespace");
            AnimationWire.checkedHash(sha256);
        }
    }
    public record AudioPlay(String event, String dimension, Vec origin, float volume, float pitch) implements Operation {
        public AudioPlay {
            Visuals.resource(event); Visuals.resource(dimension); Objects.requireNonNull(origin);
            Visuals.finite(volume, pitch);
            if (volume < 0 || volume > 4 || pitch < .1f || pitch > 4) throw new IllegalArgumentException("Audio parameters");
        }
    }
    public record MeshReference(ActionId id, String sha256) implements Operation {
        public MeshReference { Objects.requireNonNull(id); Visuals.resource(id.value()); AnimationWire.checkedHash(sha256); }
    }

    public record Mask(HeldMask mask) implements Operation {}

    public record Define(Asset asset) implements Operation {}

    public record Put(Instance instance) implements Operation {}

    public record TransformUpdate(UUID instance, long generation, Transform transform) implements Operation {
        public TransformUpdate {
            Objects.requireNonNull(instance); Objects.requireNonNull(transform);
            if (generation < 1) throw new IllegalArgumentException("Visual generation");
        }
    }

    public record Remove(UUID instance, long generation) implements Operation {}

    public record Animate(Animation animation) implements Operation {}

    public record Clear() implements Operation {}

    public record Heartbeat() implements Operation {}

    public record Nodes(UUID instance, long generation, List<Node> upserts, List<String> removes)
            implements Operation {
        public Nodes {
            Objects.requireNonNull(instance);
            upserts = List.copyOf(upserts);
            removes = List.copyOf(removes);
            if (generation < 1
                    || upserts.size() > 32
                    || removes.size() > 32
                    || upserts.stream().map(Node::key).distinct().count() != upserts.size()
                    || removes.stream().distinct().count() != removes.size())
                throw new IllegalArgumentException("Invalid visual node delta");
            for (String key : removes) {
                Visuals.key(key);
                if (upserts.stream().anyMatch(n -> n.key().equals(key)))
                    throw new IllegalArgumentException("Overlapping visual delta");
            }
        }
    }

    public record Frame(long epoch, long sequence, long sentMillis, Operation operation) {
        public Frame {
            if (sequence < 0 || sentMillis < 0)
                throw new IllegalArgumentException("Invalid visual clock");
            Objects.requireNonNull(operation);
        }
    }

    private static final List<Class<? extends Operation>> OPERATIONS =
            List.of(
                    Define.class,
                    Put.class,
                    Remove.class,
                    Animate.class,
                    Clear.class,
                    Heartbeat.class,
                    Nodes.class,
                    Mask.class,
                    MeshChunk.class,
                    Pose.class,
                    TimedAnimate.class,
                    CueEvent.class,
                    CueBatch.class,
                    Prepare.class,
                    SurfaceMotion.class,
                    Lease.class,
                    Present.class,
                    MaterialState.class,
                    TintState.class,
                    TransformUpdate.class,
                    MeshReference.class, ResourceChunk.class, ResourceReference.class, AudioPlay.class,
                    Unprepare.class, ForgetAsset.class, ForgetMesh.class, ResourceRelease.class,
                    TimedTrackTemplate.class, TimedTrackReference.class);
    private static final Set<Class<?>> RECORDS =
            Set.of(
                    HeldPose.class,
                    HeldMask.class,
                    Vec.class,
                    Rotation.class,
                    Transform.class,
                    Attachment.class,
                    Model.class,
                    Part.class,
                    Asset.class,
                    Node.class,
                    Instance.class,
                    Keyframe.class,
                    Animation.class,
                    Define.class,
                    Put.class,
                    Remove.class,
                    Animate.class,
                    Clear.class,
                    Heartbeat.class,
                    Nodes.class,
                    Mask.class,
                    Pose.class,
                    TimedAnimate.class,
                    CueEvent.class,
                    Cue.class,
                    CueBatch.class,
                    Prepare.class,
                    Surface.class,
                    SurfaceMotion.class,
                    Presentation.class,
                    Present.class,
                    Material.class,
                    MaterialState.class,
                    Tint.class,
                    TintState.class,
                    TransformUpdate.class,
                    MeshReference.class, ResourceReference.class, AudioPlay.class, Unprepare.class,
                    ForgetAsset.class, ForgetMesh.class, ResourceRelease.class,
                    TimedTrackTemplate.class, TimedTrackReference.class);

    public static byte[] encode(Frame frame) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(version(frame.operation));
            out.writeLong(frame.epoch);
            out.writeLong(frame.sequence);
            out.writeLong(frame.sentMillis);
            int kind = OPERATIONS.indexOf(frame.operation.getClass());
            if (kind < 0) throw new IllegalArgumentException("Unknown visual operation");
            out.writeByte(kind);
            if (frame.operation instanceof Lease lease) {
                out.writeShort(lease.instances().size());
                for (UUID id : lease.instances()) {
                    out.writeLong(id.getMostSignificantBits());
                    out.writeLong(id.getLeastSignificantBits());
                }
                out.writeInt(lease.timeoutMillis());
            } else if (frame.operation instanceof ResourceChunk c) {
                string(out, c.namespace()); string(out, c.sha256()); out.writeShort(c.index());
                out.writeShort(c.count()); out.writeInt(c.totalBytes()); out.writeShort(c.bytes.length); out.write(c.bytes);
            } else if (frame.operation instanceof MeshChunk c) {
                string(out, c.id.value());
                string(out, c.sha256);
                out.writeByte(c.index);
                out.writeByte(c.count);
                out.writeInt(c.totalBytes);
                out.writeShort(c.bytes.length);
                out.write(c.bytes);
            } else if (frame.operation instanceof Put p) {
                writeInstance(out, p.instance());
            } else write(out, frame.operation.getClass(), frame.operation, 0);
            out.flush();
            if (bytes.size() > Wire.MAX_BYTES - 80)
                throw new IllegalArgumentException("Visual frame exceeds payload budget");
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Invalid visual schema", e);
        }
    }

    private static void writeUuid(DataOutputStream out, UUID id) throws IOException {
        out.writeBoolean(id != null);
        if (id != null) { out.writeLong(id.getMostSignificantBits()); out.writeLong(id.getLeastSignificantBits()); }
    }

    private static void writeVec(DataOutputStream out, Vec v) throws IOException {
        out.writeDouble(v.x()); out.writeDouble(v.y()); out.writeDouble(v.z());
    }

    private static void writeTransform(DataOutputStream out, Transform t) throws IOException {
        writeVec(out, t.position());
        var r = t.rotation();
        out.writeFloat(r.x()); out.writeFloat(r.y()); out.writeFloat(r.z()); out.writeFloat(r.w());
        writeVec(out, t.scale());
    }

    private static void writeAttachment(DataOutputStream out, Attachment a) throws IOException {
        out.writeByte(a.target().ordinal()); string(out, a.dimension());
        writeUuid(out, a.entity()); writeUuid(out, a.parent()); string(out, a.node());
        out.writeByte(a.bone().ordinal()); writeVec(out, a.offset());
    }

    private static void writeInstance(DataOutputStream out, Instance i) throws IOException {
        writeUuid(out, i.id()); out.writeLong(i.generation()); string(out, i.asset().value());
        writeAttachment(out, i.attachment()); writeTransform(out, i.transform());
        out.writeByte(i.nodes().size());
        for (var node : i.nodes()) {
            string(out, node.key()); out.writeBoolean(node.visible()); writeTransform(out, node.transform());
            out.writeInt(node.model()); out.writeInt(node.tip()); out.writeByte(node.path().size());
            for (var path : node.path()) writeAttachment(out, path);
            out.writeBoolean(node.throughView());
        }
    }

    public static Frame decode(byte[] data) {
        if (data.length > Wire.MAX_BYTES - 80)
            throw new IllegalArgumentException("Oversized visual frame");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(data));
            int version = in.readUnsignedByte();
            if (version < 1 || version > Visuals.VERSION)
                throw new IllegalArgumentException("Unsupported visual protocol");
            long epoch = in.readLong(), sequence = in.readLong(), sent = in.readLong();
            int kind = in.readUnsignedByte();
            if (kind >= OPERATIONS.size()
                    || version < 2 && kind == 7
                    || version < 3 && kind >= 8
                    || version < 5 && kind >= 10
                    || version < 6 && kind == 12
                    || version < 7 && kind >= 13
                    || version < 8 && kind >= 17)
                throw new IllegalArgumentException("Unknown visual operation");
            Operation op;
            if (kind == 15) {
                int count = in.readUnsignedShort();
                if (count < 1 || count > 256 || count * 16 + 4 > in.available())
                    throw new IllegalArgumentException("Visual lease payload limit");
                var ids = new ArrayList<UUID>(count);
                for (int n = 0; n < count; n++) ids.add(new UUID(in.readLong(), in.readLong()));
                op = new Lease(ids, in.readInt());
            } else if (OPERATIONS.get(kind) == ResourceChunk.class) {
                var namespace = string(in); var sha = string(in); int index = in.readUnsignedShort(), count = in.readUnsignedShort(), total = in.readInt(), length = in.readUnsignedShort();
                int chunkBytes = version >= Visuals.WIDE_RESOURCE_CHUNK_VERSION
                        ? ResourceChunk.WIDE_BYTES : ResourceChunk.LEGACY_BYTES;
                if (length > chunkBytes || length > in.available()) throw new IllegalArgumentException("Resource chunk payload");
                op = new ResourceChunk(namespace, sha, index, count, total, chunkBytes, in.readNBytes(length));
            } else if (kind == 8) {
                var id = new ActionId(string(in));
                var sha = string(in);
                int index = in.readUnsignedByte(),
                        count = in.readUnsignedByte(),
                        total = in.readInt(),
                        length = in.readUnsignedShort();
                if (length > MeshChunk.CHUNK_BYTES || length > in.available())
                    throw new IllegalArgumentException("Mesh chunk payload limit");
                op = new MeshChunk(id, sha, index, count, total, in.readNBytes(length));
            } else op = (Operation) read(in, OPERATIONS.get(kind), 0);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing visual bytes");
            if (version < version(op))
                throw new IllegalArgumentException("Visual operation requires a newer schema");
            return new Frame(epoch, sequence, sent, op);
        } catch (IOException | ReflectiveOperationException | ClassCastException e) {
            throw new IllegalArgumentException("Malformed visual frame", e);
        }
    }

    static boolean bodyRoots(Asset asset) {
        return asset.parts().stream().anyMatch(part -> part.bone() == Bone.BODY_ROOT);
    }
    static boolean bodyRoots(Instance instance) {
        return instance.attachment().bone() == Bone.BODY_ROOT || instance.nodes().stream()
                .flatMap(node -> node.path().stream()).anyMatch(a -> a.bone() == Bone.BODY_ROOT);
    }

    static boolean equipmentSockets(Asset asset) {
        return asset.parts().stream().anyMatch(part -> part.bone().equipmentSocket());
    }

    static boolean equipmentSockets(Instance instance) {
        return instance.attachment().bone().equipmentSocket()
                || instance.nodes().stream()
                        .flatMap(node -> node.path().stream())
                        .anyMatch(attachment -> attachment.bone().equipmentSocket());
    }

    private static int version(Operation operation) {
        return switch (operation) {
            case MeshReference ignored -> 13;
            case ResourceChunk chunk -> chunk.chunkBytes() == ResourceChunk.WIDE_BYTES ? Visuals.WIDE_RESOURCE_CHUNK_VERSION : 13;
            case ResourceReference ignored -> 13;
            case ResourceRelease ignored -> Visuals.RESOURCE_RELEASE_VERSION;
            case AudioPlay ignored -> 13;
            case TransformUpdate ignored -> 12;
            case TintState ignored -> 9;
            case MaterialState ignored -> 8;
            case Present ignored -> 7;
            case Prepare ignored -> 7;
            case Unprepare ignored -> Visuals.PREPARE_RELEASE_VERSION;
            case ForgetAsset ignored -> Visuals.DEFINITION_RETIREMENT_VERSION;
            case ForgetMesh ignored -> Visuals.DEFINITION_RETIREMENT_VERSION;
            case SurfaceMotion ignored -> 7;
            case Lease ignored -> 7;
            case Define define -> bodyRoots(define.asset()) ? 9
                    : define.asset().parts().stream().anyMatch(part -> part.view() == View.FIRST_PERSON)
                    ? 7 : equipmentSockets(define.asset()) ? 4 : 1;
            case Put put -> put.instance().attachment().bone() == Bone.MOB_BODY ? Visuals.MOB_BODY_VERSION
                    : bodyRoots(put.instance()) ? 9 : equipmentSockets(put.instance()) ? 4 : 1;
            case Nodes nodes -> nodes.upserts().stream().flatMap(node -> node.path().stream())
                    .anyMatch(a -> a.bone() == Bone.BODY_ROOT) ? 9 :
                    nodes.upserts().stream()
                                    .flatMap(node -> node.path().stream())
                                    .anyMatch(attachment -> attachment.bone().equipmentSocket())
                            ? 4
                            : 1;
            case MeshChunk ignored -> 3;
            case Pose ignored -> 3;
            case Mask ignored -> 2;
            case TimedAnimate ignored -> 5;
            case TimedTrackTemplate ignored -> Visuals.TIMED_TRACK_TEMPLATE_VERSION;
            case TimedTrackReference ignored -> Visuals.TIMED_TRACK_TEMPLATE_VERSION;
            case CueEvent ignored -> 5;
            case CueBatch ignored -> 6;
            default -> 1;
        };
    }

    private static void write(DataOutputStream out, Type type, Object value, int depth)
            throws IOException, ReflectiveOperationException {
        if (depth > 12) throw new IllegalArgumentException("Visual nesting limit");
        if (type instanceof ParameterizedType p && p.getRawType() == List.class) {
            var list = (List<?>) value;
            if (list.size() > 32) throw new IllegalArgumentException("Visual list limit");
            out.writeByte(list.size());
            for (var item : list) write(out, p.getActualTypeArguments()[0], item, depth + 1);
            return;
        }
        Class<?> c = (Class<?>) type;
        if (c == int.class) {
            out.writeInt((Integer) value);
            return;
        }
        if (c == long.class) {
            out.writeLong((Long) value);
            return;
        }
        if (c == float.class) {
            out.writeFloat((Float) value);
            return;
        }
        if (c == double.class) {
            out.writeDouble((Double) value);
            return;
        }
        if (c == boolean.class) {
            out.writeBoolean((Boolean) value);
            return;
        }
        if (c == String.class) {
            string(out, (String) value);
            return;
        }
        if (c == UUID.class) {
            out.writeBoolean(value != null);
            if (value != null) {
                out.writeLong(((UUID) value).getMostSignificantBits());
                out.writeLong(((UUID) value).getLeastSignificantBits());
            }
            return;
        }
        if (c == ActionId.class) {
            string(out, ((ActionId) value).value());
            return;
        }
        if (c.isEnum() && c.getEnclosingClass() == Visuals.class) {
            out.writeByte(((Enum<?>) value).ordinal());
            return;
        }
        if (!RECORDS.contains(c)) throw new IllegalArgumentException("Unknown visual schema type");
        for (var component : SCHEMAS.get(c).components())
            write(
                    out,
                    component.type(),
                    component.accessor().invoke(value),
                    depth + 1);
    }

    private static Object read(DataInputStream in, Type type, int depth)
            throws IOException, ReflectiveOperationException {
        if (depth > 12) throw new IllegalArgumentException("Visual nesting limit");
        if (type instanceof ParameterizedType p && p.getRawType() == List.class) {
            int n = in.readUnsignedByte();
            if (n > 32) throw new IllegalArgumentException("Visual list limit");
            var list = new ArrayList<>();
            for (int i = 0; i < n; i++)
                list.add(read(in, p.getActualTypeArguments()[0], depth + 1));
            return List.copyOf(list);
        }
        Class<?> c = (Class<?>) type;
        if (c == int.class) return in.readInt();
        if (c == long.class) return in.readLong();
        if (c == float.class) return in.readFloat();
        if (c == double.class) return in.readDouble();
        if (c == boolean.class) return bool(in);
        if (c == String.class) return string(in);
        if (c == UUID.class) return bool(in) ? new UUID(in.readLong(), in.readLong()) : null;
        if (c == ActionId.class) return new ActionId(string(in));
        if (c.isEnum() && c.getEnclosingClass() == Visuals.class) {
            int index = in.readUnsignedByte();
            var constants = c.getEnumConstants();
            if (index >= constants.length)
                throw new IllegalArgumentException("Unknown visual enum");
            return constants[index];
        }
        if (!RECORDS.contains(c)) throw new IllegalArgumentException("Unknown visual schema type");
        var schema = SCHEMAS.get(c);
        var components = schema.components();
        var args = new Object[components.length];
        for (int i = 0; i < args.length; i++) {
            args[i] = read(in, components[i].type(), depth + 1);
        }
        return schema.constructor().newInstance(args);
    }

    private static boolean bool(DataInputStream in) throws IOException {
        int b = in.readUnsignedByte();
        if (b > 1) throw new IllegalArgumentException("Invalid visual boolean");
        return b == 1;
    }

    private static void string(DataOutputStream out, String value) throws IOException {
        Objects.requireNonNull(value);
        byte[] b = value.getBytes(StandardCharsets.UTF_8);
        if (b.length > 1024) throw new IllegalArgumentException("Visual string limit");
        out.writeShort(b.length);
        out.write(b);
    }

    private static String string(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        if (n > 1024) throw new IllegalArgumentException("Visual string limit");
        byte[] b = in.readNBytes(n);
        if (b.length != n) throw new EOFException();
        String s = new String(b, StandardCharsets.UTF_8);
        if (!Arrays.equals(b, s.getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("Malformed visual UTF-8");
        return s;
    }
}
