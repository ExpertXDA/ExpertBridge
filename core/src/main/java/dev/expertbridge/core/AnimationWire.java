package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Binary32Track;
import dev.expertbridge.api.Binary32Encoding;
import dev.expertbridge.api.CompactScalarEncoding;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.api.Animations.Vector;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

public final class AnimationWire {
    // Asset bytes remain stable across capability-only negotiation versions.
    private static final int CLIP_FORMAT = 2;
    public static final int CHUNK_BYTES = 24_576;
    public static final int SCENE_BYTES = 128 * 1024;
    public static final int ASSET_BYTES = Animations.MAX_CLIP_ENCODED_BYTES;
    private static final long MONOTONIC_LIMIT_MS = Long.MAX_VALUE / 1_000_000;

    private AnimationWire() {}

    public sealed interface Message
            permits Pose,
                    Play,
                    Stop,
                    Chunk,
                    TickClock,
                    PlayGroup,
                    SceneStart,
                    ScenePart,
                    Heartbeat {}

    public record Actor(UUID id, long generation, Kind kind, Binding binding) {
        public Actor {
            Objects.requireNonNull(id);
            Objects.requireNonNull(kind);
            Objects.requireNonNull(binding);
            if (generation < 1
                    || (kind == Kind.MODEL) != (binding.modelGeneration() > 0)
                    || (kind == Kind.PREVIEW) != !binding.previewNode().isEmpty())
                throw new IllegalArgumentException("Actor binding");
        }
    }

    public record Pose(
            Actor actor,
            UUID session,
            UUID source,
            boolean initial,
            Layer layer,
            long started,
            long sampled,
            Map<String, Transform> values, ScalarPose scalarPose)
            implements Message {
        public Pose(Actor actor, UUID session, UUID source, boolean initial, Layer layer,
                    long started, long sampled, Map<String, Transform> values) {
            this(actor, session, source, initial, layer, started, sampled, values, null);
        }
        public Pose {
            values = Map.copyOf(values);
        }
    }

    public record Play(
            Actor actor,
            UUID session,
            UUID source,
            boolean initial,
            Layer layer,
            long started,
            long sampled,
            String hash,
            Loop loop,
            int repetitions,
            float speed,
            double position,
            boolean paused,
            boolean mirror,
            Clock clock,
            long tickTime,
            int markerRevision,
            Transform rootAlignment)
            implements Message {
        public Play {
            new Playback(loop, repetitions, speed, 0, mirror, clock);
            if (tickTime < 0 || markerRevision < 0)
                throw new IllegalArgumentException("Playback clock");
            if (!Double.isFinite(position)
                    || position < 0
                    || position > (double) Animations.MAX_DURATION * 1000)
                throw new IllegalArgumentException("Position");
            if (rootAlignment != null) {
                if (rootAlignment.translation() == null || rootAlignment.rotation() == null)
                    throw new IllegalArgumentException("Root alignment transform");
                Animations.HUMANOID.validate(Map.of("root", rootAlignment));
            }
            hash = checkedHash(hash);
        }
    }

    public record Heartbeat() implements Message {}

    public record TickClock(long sampled, long tickTime) implements Message {
        public TickClock {
            if (tickTime < 0) throw new IllegalArgumentException("Tick clock");
        }
    }

    public record PlayGroup(List<Play> roles) implements Message {
        public PlayGroup {
            roles = List.copyOf(roles);
            if (roles.isEmpty()
                    || roles.size() > 8
                    || roles.stream().anyMatch(p -> !p.initial())
                    || roles.stream().map(Play::session).distinct().count() != roles.size())
                throw new IllegalArgumentException("Scene playback group");
        }
    }

    public record SceneStart(List<Message> roles) implements Message {
        public SceneStart {
            roles = List.copyOf(roles);
            if (roles.isEmpty()
                    || roles.size() > 8
                    || roles.stream()
                            .anyMatch(
                                    role ->
                                            !(role instanceof Play play && play.initial
                                                    || role instanceof Pose pose && pose.initial)))
                throw new IllegalArgumentException("Scene start roles");
        }
    }

    public record ScenePart(UUID transfer, int size, int index, byte[] data) implements Message {
        public ScenePart {
            Objects.requireNonNull(transfer);
            if (size < 1
                    || size > SCENE_BYTES
                    || index < 0
                    || index >= count(size)
                    || data.length != Math.min(CHUNK_BYTES, size - index * CHUNK_BYTES))
                throw new IllegalArgumentException("Scene part bounds");
            data = data.clone();
        }

        @Override
        public byte[] data() {
            return data.clone();
        }
    }

    public record Stop(UUID session, int fadeMs) implements Message {
        public Stop {
            if (fadeMs < 0 || fadeMs > 5000) throw new IllegalArgumentException("Fade");
        }
    }

    public record Chunk(String hash, int size, int index, byte[] data) implements Message {
        public Chunk {
            hash = checkedHash(hash);
            if (size < 1
                    || size > ASSET_BYTES
                    || index < 0
                    || index >= count(size)
                    || data.length != Math.min(CHUNK_BYTES, size - index * CHUNK_BYTES))
                throw new IllegalArgumentException("Asset chunk bounds");
            data = data.clone();
        }

        @Override
        public byte[] data() {
            return data.clone();
        }
    }

    public static int count(int size) {
        return (size + CHUNK_BYTES - 1) / CHUNK_BYTES;
    }

    public static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    public static String checkedHash(String hash) {
        if (hash == null || !hash.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Asset hash");
        return hash;
    }

    public static byte[] encode(Message message) {
        return write(
                out -> {
                    switch (message) {
                        case Pose pose -> {
                            out.writeByte(pose.scalarPose() == null ? 0 : pose.scalarPose().requiresBinary32Data() ? 10 : 9);
                            pose(out, pose);
                        }
                        case Play play -> {
                            out.writeByte(1);
                            play(out, play);
                        }
                        case Heartbeat ignored -> out.writeByte(8);
                        case TickClock tick -> {
                            out.writeByte(4);
                            out.writeLong(tick.sampled);
                            out.writeLong(tick.tickTime);
                        }
                        case PlayGroup group -> {
                            out.writeByte(5);
                            out.writeByte(group.roles.size());
                            for (Play play : group.roles) play(out, play);
                        }
                        case ScenePart part -> {
                            out.writeByte(7);
                            uuid(out, part.transfer);
                            out.writeInt(part.size);
                            out.writeByte(part.index);
                            out.write(part.data);
                        }
                        case SceneStart group -> {
                            out.writeByte(6);
                            out.writeByte(group.roles.size());
                            for (Message role : group.roles) {
                                switch (role) {
                                    case Play play -> {
                                        out.writeBoolean(true);
                                        play(out, play);
                                    }
                                    case Pose pose -> {
                                        out.writeByte(pose.scalarPose() == null ? 0 : pose.scalarPose().requiresBinary32Data() ? 3 : 2);
                                        pose(out, pose);
                                    }
                                    default ->
                                            throw new IllegalArgumentException("Scene role type");
                                }
                            }
                        }
                        case Stop stop -> {
                            out.writeByte(2);
                            uuid(out, stop.session);
                            out.writeShort(stop.fadeMs);
                        }
                        case Chunk chunk -> {
                            out.writeByte(3);
                            out.writeUTF(chunk.hash);
                            out.writeInt(chunk.size);
                            out.writeByte(chunk.index);
                            out.write(chunk.data);
                        }
                    }
                });
    }

    public static Message decode(byte[] bytes) {
        if (bytes.length > Wire.MAX_BYTES - 32)
            throw new IllegalArgumentException("Animation payload size");
        return decodeMessage(bytes, false);
    }

    public static SceneStart decodeScene(byte[] bytes) {
        if (bytes.length < 1 || bytes.length > SCENE_BYTES || bytes[0] != 6)
            throw new IllegalArgumentException("Scene payload bounds");
        return (SceneStart) decodeMessage(bytes, true);
    }

    private static Message decodeMessage(byte[] bytes, boolean scene) {
        return read(
                bytes,
                in -> {
                    int type = in.readUnsignedByte();
                    if (type == 2) return new Stop(uuid(in), in.readUnsignedShort());
                    if (type == 3)
                        return new Chunk(
                                in.readUTF(),
                                in.readInt(),
                                in.readUnsignedByte(),
                                in.readAllBytes());
                    if (type == 8) return new Heartbeat();
                    if (type == 4) return new TickClock(in.readLong(), in.readLong());
                    if (type == 5) {
                        int count = in.readUnsignedByte();
                        if (count < 1 || count > 8)
                            throw new IllegalArgumentException("Scene role count");
                        var roles = new ArrayList<Play>(count);
                        for (int i = 0; i < count; i++) roles.add(play(in, header(in)));
                        return new PlayGroup(roles);
                    }
                    if (type == 7)
                        return new ScenePart(
                                uuid(in), in.readInt(), in.readUnsignedByte(), in.readAllBytes());
                    if (type == 6 && scene) {
                        int count = in.readUnsignedByte();
                        if (count < 1 || count > 8)
                            throw new IllegalArgumentException("Scene role count");
                        var roles = new ArrayList<Message>(count);
                        for (int i = 0; i < count; i++) {
                            int roleType = in.readUnsignedByte();
                            if (roleType > 3) throw new IllegalArgumentException("Scene role type");
                            var header = header(in);
                            roles.add(roleType == 1 ? play(in, header) : pose(in, header, roleType >= 2, roleType == 3));
                        }
                        return new SceneStart(roles);
                    }
                    if (type != 0 && type != 1 && type != 9 && type != 10)
                        throw new IllegalArgumentException("Unknown animation message");
                    var header = header(in);
                    if (type == 1) return play(in, header);
                    return pose(in, header, type >= 9, type == 10);
                });
    }

    private static Pose pose(DataInputStream in, Header header, boolean scalar, boolean binary32) throws IOException {
        int size = size(in);
        var transforms = new HashMap<String, Transform>();
        for (int i = 0; i < size; i++)
            if (transforms.put(in.readUTF(), transform(in)) != null)
                throw new IllegalArgumentException("Duplicate bone");
        return new Pose(
                header.actor,
                header.id,
                header.source,
                header.initial,
                header.layer,
                header.started,
                header.sampled,
                new PoseFrame(1, 0, transforms, Map.of()).pose(), scalar ? scalarPose(in, binary32) : null);
    }

    private static void pose(DataOutputStream out, Pose pose) throws IOException {
        session(
                out,
                pose.actor,
                pose.session,
                pose.source,
                pose.initial,
                pose.layer,
                pose.started,
                pose.sampled);
        out.writeByte(pose.values.size());
        for (var entry : new TreeMap<>(pose.values).entrySet()) {
            out.writeUTF(entry.getKey());
            transform(out, entry.getValue());
        }
        if (pose.scalarPose() != null) scalarPose(out, pose.scalarPose());
    }

    private static void scalarPose(DataOutputStream out, ScalarPose pose) throws IOException {
        out.writeShort(pose.values().size());
        for (var entry : new TreeMap<>(pose.values()).entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeByte(entry.getValue().unit().ordinal());
            out.writeDouble(entry.getValue().value());
            out.writeByte(entry.getValue().interpolation().ordinal());
        }
        if (pose.requiresBinary32Data()) {
            out.writeShort(pose.binary32().size());
            for (var entry : new TreeMap<>(pose.binary32()).entrySet()) {
                out.writeUTF(entry.getKey()); out.writeByte(entry.getValue().unit().ordinal());
                out.writeInt(entry.getValue().bits()); out.writeByte(entry.getValue().interpolation().ordinal());
            }
        }
    }
    /** Targets are ASCII by API contract. Bound the UTF allocation before reading it. */
    private static String scalarTarget(DataInputStream in) throws IOException {
        int bytes=in.readUnsignedShort();
        if(bytes<1 || bytes>96 || bytes>in.available()) throw new IllegalArgumentException("Scalar target bytes");
        byte[] raw=new byte[bytes]; in.readFully(raw);
        for(byte b:raw) if(b<=0 || b>=127) throw new IllegalArgumentException("Scalar target encoding");
        String target=new String(raw,java.nio.charset.StandardCharsets.US_ASCII);
        if(!target.matches("[a-zA-Z0-9_./-]{1,96}")) throw new IllegalArgumentException("Scalar target");
        return target;
    }
    private static ScalarPose scalarPose(DataInputStream in, boolean typed) throws IOException {
        int start=in.available(), count=in.readUnsignedShort();
        if(count>1024) throw new IllegalArgumentException("Scalar pose count");
        var values=new LinkedHashMap<String,ScalarValue>();
        for(int i=0;i<count;i++) {
            String target=scalarTarget(in);
            if(start-in.available()+10>16384) throw new IllegalArgumentException("Scalar snapshot wire budget");
            var v=new ScalarValue(value(in,ScalarUnit.values()),in.readDouble(),value(in,CurveInterpolation.values()));
            if(values.put(target,v)!=null) throw new IllegalArgumentException("Duplicate scalar target");
        }
        var data=new LinkedHashMap<String,Binary32Value>();
        if(typed) {
            int dataCount=in.readUnsignedShort();
            if(dataCount<1 || count+dataCount>1024) throw new IllegalArgumentException("Binary32 pose count");
            for(int i=0;i<dataCount;i++) {
                String target=scalarTarget(in);
                if(start-in.available()+6>16384) throw new IllegalArgumentException("Scalar snapshot wire budget");
                var v=new Binary32Value(value(in,ScalarUnit.values()),in.readInt(),value(in,CurveInterpolation.values()));
                if(values.containsKey(target) || data.put(target,v)!=null) throw new IllegalArgumentException("Duplicate binary32 target");
            }
        }
        return new ScalarPose(values,data);
    }

    private record Header(
            Actor actor,
            UUID id,
            UUID source,
            boolean initial,
            Layer layer,
            long started,
            long sampled) {}

    private static Header header(DataInputStream in) throws IOException {
        var actor =
                new Actor(
                        uuid(in),
                        in.readLong(),
                        value(in, Kind.values()),
                        new Binding(
                                in.readUTF(), in.readInt(), uuid(in), in.readLong(), in.readUTF()));
        UUID id = uuid(in), source = uuid(in);
        boolean initial = in.readBoolean();
        Layer layer = layer(in);
        long started = in.readLong(), sampled = in.readLong();
        if (started > sampled || started < -MONOTONIC_LIMIT_MS || sampled > MONOTONIC_LIMIT_MS)
            throw new IllegalArgumentException("Invalid animation time");
        return new Header(actor, id, source, initial, layer, started, sampled);
    }

    private static void play(DataOutputStream out, Play play) throws IOException {
        session(
                out,
                play.actor,
                play.session,
                play.source,
                play.initial,
                play.layer,
                play.started,
                play.sampled);
        out.writeUTF(play.hash);
        out.writeByte(play.loop.ordinal());
        out.writeShort(play.repetitions);
        out.writeFloat(play.speed);
        out.writeDouble(play.position);
        out.writeBoolean(play.paused);
        out.writeBoolean(play.mirror);
        out.writeByte(play.clock.ordinal());
        out.writeLong(play.tickTime);
        out.writeInt(play.markerRevision);
        out.writeBoolean(play.rootAlignment != null);
        if (play.rootAlignment != null) transform(out, play.rootAlignment);
    }

    private static Play play(DataInputStream in, Header h) throws IOException {
        return new Play(
                h.actor,
                h.id,
                h.source,
                h.initial,
                h.layer,
                h.started,
                h.sampled,
                in.readUTF(),
                value(in, Loop.values()),
                in.readUnsignedShort(),
                in.readFloat(),
                in.readDouble(),
                in.readBoolean(),
                in.readBoolean(),
                value(in, Clock.values()),
                in.readLong(),
                in.readInt(),
                in.readBoolean() ? transform(in) : null);
    }

    public static byte[] encodeClip(Clip clip) {
        byte[] bytes =
                writeBoundedClip(
                        out -> {
                            out.writeByte(clip.requiresBinary32Data() ? 9 : clip.sparseScalarTangents() ? 8 : clip.compactScalars() ? 7 : clip.requiresAngleCurves() ? 6 : clip.scalarProgram() != null ? (clip.scalarProgram().curves().isEmpty()?4:5) : clip.requiresScalarCurves() ? 3 : CLIP_FORMAT);
                            if(clip.requiresBinary32Data()) out.writeByte(clip.sparseScalarTangents()?1:0);
                            out.writeUTF(clip.id().value());
                            out.writeInt(clip.durationMs());
                            Rig rig = clip.rig();
                            out.writeUTF(rig.id().value());
                            out.writeInt(rig.version());
                            out.writeByte(rig.bones().size());
                            for (Bone bone : rig.bones()) {
                                out.writeUTF(bone.id());
                                out.writeUTF(bone.parent() == null ? "" : bone.parent());
                                transform(out, bone.bind());
                                out.writeByte(bits(bone.channels()));
                            }
                            out.writeByte(clip.tracks().size());
                            for (Track track : clip.tracks()) {
                                out.writeUTF(track.bone());
                                out.writeByte(track.interpolation().ordinal());
                                out.writeShort(track.keys().size());
                                for (Key key : track.keys()) {
                                    out.writeInt(key.timeMs());
                                    transform(out, key.value());
                                }
                            }
                            if (clip.requiresScalarCurves()) {
                                out.writeInt(clip.loopStartMs()); out.writeInt(clip.loopEndMs());
                                if(clip.compactScalars())compactCurves(out,clip.scalarTracks(),clip.sparseScalarTangents());
                                else {out.writeShort(clip.scalarTracks().size());
                                for (ScalarTrack track : clip.scalarTracks()) {
                                    out.writeUTF(track.target()); out.writeByte(track.unit().ordinal());
                                    out.writeByte(track.interpolation().ordinal()); out.writeShort(track.keys().size());
                                    for (int k = 0; k < track.keyCount(); k++) {
                                        out.writeDouble(track.keyTime(k)); out.writeDouble(track.keyValue(k)); out.writeDouble(track.keyTangent(k));
                                    }
                                }
                            }
                            }
                            if(clip.compactScalars()){out.writeBoolean(clip.scalarProgram()!=null);if(clip.scalarProgram()!=null){scalarProgram(out,clip.scalarProgram(),clip.requiresBinary32Data());compactCurves(out,clip.scalarProgram().curves(),clip.sparseScalarTangents());if(clip.requiresBinary32Data())binary32Curves(out,clip.scalarProgram().dataCurves());}}
                            else {if(clip.requiresAngleCurves()){out.writeBoolean(clip.scalarProgram()!=null);if(clip.scalarProgram()!=null)out.writeBoolean(!clip.scalarProgram().curves().isEmpty());}
                            if (clip.scalarProgram() != null) {scalarProgram(out, clip.scalarProgram(),false);if(!clip.scalarProgram().curves().isEmpty())sampledCurves(out,clip.scalarProgram().curves());}
                            }
                            out.writeByte(clip.markers().size());
                            for (Marker marker : clip.markers()) {
                                out.writeUTF(marker.id());
                                out.writeInt(marker.timeMs());
                                out.writeByte(marker.effect().ordinal());
                            }
                        });
        if (clip.compactScalars() && bytes.length != CompactScalarEncoding.encodedBytes(clip))
            throw new IllegalStateException("Unplanned compact clip encoding");
        return bytes;
    }

    public static Clip decodeClip(byte[] bytes) {
        if (bytes.length > ASSET_BYTES) throw new IllegalArgumentException("Clip bytes limit");
        return read(
                bytes,
                in -> {
                    int format = in.readUnsignedByte();
                    if (format != CLIP_FORMAT && format != 3 && format != 4 && format != 5 && format != 6 && format != 7 && format != 8 && format != 9)
                        throw new IllegalArgumentException("Clip schema");
                    int typedFlags=format==9?in.readUnsignedByte():0;
                    if(typedFlags>1) throw new IllegalArgumentException("Typed clip flags");
                    boolean sparseTangents=format==8 || format==9 && typedFlags==1;
                    var id = new ActionId(in.readUTF());
                    int duration = in.readInt();
                    var rigId = new ActionId(in.readUTF());
                    int version = in.readInt();
                    int bones = size(in);
                    var descriptors = new ArrayList<Bone>();
                    for (int i = 0; i < bones; i++) {
                        String name = in.readUTF(), parent = in.readUTF();
                        descriptors.add(
                                new Bone(
                                        name,
                                        parent.isEmpty() ? null : parent,
                                        transform(in),
                                        channels(in)));
                    }
                    var rig = new Rig(rigId, version, descriptors);
                    int tracks = size(in), total = 0;
                    var values = new ArrayList<Track>();
                    for (int i = 0; i < tracks; i++) {
                        String bone = in.readUTF();
                        Interpolation interpolation = value(in, Interpolation.values());
                        int keys = in.readUnsignedShort();
                        if ((total += keys) > Animations.MAX_KEYS)
                            throw new IllegalArgumentException("Too many keys");
                        var frames = new ArrayList<Key>(keys);
                        for (int j = 0; j < keys; j++)
                            frames.add(new Key(in.readInt(), transform(in)));
                        values.add(new Track(bone, interpolation, frames));
                    }
                    CompactDecodeBudget compactBudget = format >= 7 ? new CompactDecodeBudget(rig, values) : null;
                    int loopStart = 0, loopEnd = duration;
                    var scalars = new ArrayList<ScalarTrack>();
                    if (format >= 3) {
                        loopStart = in.readInt(); loopEnd = in.readInt();
                        if(format>=7){scalars.addAll(compactCurves(in,compactBudget,1024,sparseTangents));total+=scalars.stream().mapToInt(t->t.keys().size()).sum();}
                        else {int scalarCount = in.readUnsignedShort();
                        if (scalarCount > 1024) throw new IllegalArgumentException("Scalar count");
                        for (int i = 0; i < scalarCount; i++) {
                            String target = in.readUTF(); ScalarUnit unit = value(in, ScalarUnit.values());
                            CurveInterpolation interpolation = value(in, CurveInterpolation.values());
                            int keys = in.readUnsignedShort();
                            if (keys < 1 || (total += keys) > Animations.MAX_KEYS || keys > in.available()/24) throw new IllegalArgumentException("Too many keys or truncated scalar payload");
                            double[] frames = new double[keys * 3];
                            for (int j=0; j<frames.length; j++) frames[j] = in.readDouble();
                            scalars.add(ScalarTrack.fromPacked(target, unit, interpolation, frames));
                        }
                    }
                    }
                    ScalarProgram program = format >= 7 ? (in.readBoolean()?compactProgram(in,compactBudget,sparseTangents,format==9):null) : format == 6 ? (in.readBoolean() ? scalarProgram(in,in.readBoolean(),total) : null) : format >= 4 ? scalarProgram(in,format==5,total) : null;
                    int count = in.readUnsignedByte();
                    if (count > 64) throw new IllegalArgumentException("Marker count");
                    if (compactBudget != null) compactBudget.metadata(384L * count);
                    var markers = new ArrayList<Marker>(count);
                    for (int i = 0; i < count; i++)
                        markers.add(
                                new Marker(
                                        in.readUTF(),
                                        in.readInt(),
                                        value(in, MarkerEffect.values())));
                    Clip result=new Clip(id, rig, duration, values, markers, scalars, loopStart, loopEnd, program,format>=7,sparseTangents);
                    if(format==9 && !result.requiresBinary32Data()) throw new IllegalArgumentException("Typed clip has no typed data");
                    if(format<6&&result.requiresAngleCurves())throw new IllegalArgumentException("Angle curve format requires version6");
                    return result;
                });
    }

    private static void scalarProgram(DataOutputStream out, ScalarProgram program,boolean typed) throws IOException {
        out.writeShort(program.nodes().size());
        for (ScalarNode n:program.nodes()) {
            if(!typed && n.requiresBinary32Data()) throw new IllegalArgumentException("Binary32 opcode requires typed format");
            out.writeByte(n.op().ordinal()); out.writeShort(n.a()); out.writeShort(n.b()); out.writeShort(n.c()); out.writeDouble(n.constant());
            if(typed) out.writeInt(n.dataBits());
        }
        out.writeShort(program.outputs().size());
        for (ScalarOutput o:program.outputs()) {
            out.writeUTF(o.target()); out.writeByte(o.unit().ordinal()); out.writeShort(o.node());
            if(typed) out.writeByte(o.type().ordinal());
        }
    }
    private static ScalarNode scalarNode(DataInputStream in,boolean typed) throws IOException {
        ScalarOp op=value(in,ScalarOp.values());
        if(!typed && op.ordinal()>=ScalarOp.BINARY32_CONSTANT.ordinal())
            throw new IllegalArgumentException("Binary32 opcode requires typed format");
        return new ScalarNode(op,in.readShort(),in.readShort(),in.readShort(),in.readDouble(),typed?in.readInt():0);
    }
    private static ScalarProgram scalarProgram(DataInputStream in,boolean sampled,int existingKeys) throws IOException {
        int count=in.readUnsignedShort();
        if(count<1||count>Animations.MAX_SCALAR_NODES) throw new IllegalArgumentException("Scalar node count");
        if(count>in.available()/15) throw new IllegalArgumentException("Truncated scalar nodes");
        var nodes=new ArrayList<ScalarNode>(count);
        for(int i=0;i<count;i++) nodes.add(scalarNode(in,false));
        int outputs=in.readUnsignedShort();
        if(outputs<1||outputs>1024) throw new IllegalArgumentException("Scalar output count");
        var values=new ArrayList<ScalarOutput>(outputs);
        for(int i=0;i<outputs;i++) values.add(new ScalarOutput(scalarTarget(in),value(in,ScalarUnit.values()),in.readUnsignedShort()));
        return new ScalarProgram(nodes,values,sampled?sampledCurves(in,existingKeys):List.of());
    }
    private static ScalarProgram compactProgram(DataInputStream in,CompactDecodeBudget budget,boolean sparseTangents,boolean typed)throws IOException {
        int count=in.readUnsignedShort();
        if(count<1||count>Animations.MAX_SCALAR_NODES) throw new IllegalArgumentException("Scalar node count");
        budget.metadata((typed?96L:80L)*count);
        if(count>in.available()/(typed?19:15)) throw new IllegalArgumentException("Truncated scalar nodes");
        var nodes=new ArrayList<ScalarNode>(count);
        for(int i=0;i<count;i++) nodes.add(scalarNode(in,typed));
        int countOut=in.readUnsignedShort();
        if(countOut<1||countOut>1024) throw new IllegalArgumentException("Scalar output count");
        budget.metadata(384L*countOut);
        var outputs=new ArrayList<ScalarOutput>(countOut);
        for(int i=0;i<countOut;i++) {
            String target=scalarTarget(in); ScalarUnit unit=value(in,ScalarUnit.values()); int node=in.readUnsignedShort();
            outputs.add(new ScalarOutput(target,unit,node,typed?value(in,ValueType.values()):ValueType.SCALAR));
        }
        List<ScalarTrack> curves=compactCurves(in,budget,128,sparseTangents);
        List<Binary32Track> data=typed?binary32Curves(in,budget,128-curves.size()):List.of();
        return new ScalarProgram(nodes,outputs,curves,data);
    }
    private static void binary32Curves(DataOutputStream out,List<Binary32Track> curves)throws IOException {
        var layout=Binary32Encoding.layout(curves);
        out.writeShort(layout.timeVectors().size());
        for(Binary32Track track:layout.timeVectors()) {
            out.writeShort(track.keyCount());
            for(int i=0;i<track.keyCount();i++) out.writeDouble(track.keyTime(i));
        }
        out.writeShort(layout.curves().size());
        for(var encoded:layout.curves()) {
            Binary32Track track=encoded.track();
            out.writeUTF(track.target()); out.writeShort(encoded.vectorIndex());
            for(int i=0;i<track.keyCount();i++) out.writeInt(track.keyBits(i));
        }
    }
    private static List<Binary32Track> binary32Curves(DataInputStream in,CompactDecodeBudget budget,int trackLimit)throws IOException {
        int count=in.readUnsignedShort();
        if(count>trackLimit) throw new IllegalArgumentException("Binary32 time vector count");
        var times=new ArrayList<double[]>(); int timeCount=0;
        for(int i=0;i<count;i++) {
            int length=in.readUnsignedShort();
            if(length<1 || length>Animations.MAX_COMPACT_TRACK_KEYS || (timeCount+=length)>budget.remainingKeys() || length>in.available()/8)
                throw new IllegalArgumentException("Binary32 time vector budget");
            double[] vector=new double[length]; double previous=-1;
            for(int k=0;k<length;k++) {
                double t=in.readDouble();
                if(!Double.isFinite(t)||t<0||t>Animations.MAX_DURATION||t<=previous||previous>=0&&t-previous<1e-6)
                    throw new IllegalArgumentException("Binary32 time order");
                vector[k]=t; previous=t;
            }
            times.add(vector);
        }
        int tracks=in.readUnsignedShort();
        if(tracks>trackLimit) throw new IllegalArgumentException("Binary32 curve count");
        var result=new ArrayList<Binary32Track>();
        for(int i=0;i<tracks;i++) {
            String target=scalarTarget(in); int index=in.readUnsignedShort();
            if(index>=times.size()) throw new IllegalArgumentException("Binary32 curve time reference");
            double[] vector=times.get(index);
            budget.curve(vector.length);
            if(vector.length>in.available()/4) throw new IllegalArgumentException("Truncated binary32 payload");
            int[] bits=new int[vector.length];
            for(int k=0;k<bits.length;k++) bits[k]=in.readInt();
            result.add(new Binary32Track(target,vector,bits));
        }
        return result;
    }
    /** The API layout is also used by import-side exact encoded-size selection.
     * Format7 decisions/bytes stay unchanged; only explicit format8 permits masks. */
    private static void compactCurves(DataOutputStream out,List<ScalarTrack> curves,boolean sparseTangents)throws IOException{
        var layout=CompactScalarEncoding.layout(curves,sparseTangents);
        out.writeShort(layout.timeVectors().size());
        for(var curve:layout.timeVectors()) {
            out.writeShort(curve.keyCount());
            for(int k=0;k<curve.keyCount();k++)out.writeDouble(curve.keyTime(k));
        }
        out.writeShort(layout.curves().size());
        for(var encoded:layout.curves()) {
            var curve=encoded.track();int flags=encoded.flags();
            out.writeUTF(curve.target());out.writeByte(curve.unit().ordinal());
            out.writeByte(curve.interpolation().ordinal());out.writeShort(encoded.vectorIndex());out.writeByte(flags);
            if((flags&4)!=0)for(int base=0;base<curve.keyCount();base+=8) {
                int mask=0;
                for(int bit=0;bit<8&&base+bit<curve.keyCount();bit++)
                    if(Double.doubleToRawLongBits(curve.keyTangent(base+bit))!=0)mask|=1<<bit;
                out.writeByte(mask);
            }
            for(int k=0;k<curve.keyCount();k++) {
                if((flags&1)!=0)out.writeFloat((float)curve.keyValue(k));else out.writeDouble(curve.keyValue(k));
                if((flags&2)!=0||(flags&4)!=0&&Double.doubleToRawLongBits(curve.keyTangent(k))!=0)
                    out.writeDouble(curve.keyTangent(k));
            }
        }
    }
    /** One cumulative retained-byte/count ledger across direct and sampled curves.
     * Aliasing a time vector never discounts a decoded track's private key array.
     * All terms match Clip.estimatedDecodedBytes(); the final constructor still
     * independently validates the complete graph (including trailing markers). */
    private static final class CompactDecodeBudget {
        private int keys;
        private long bytes;
        CompactDecodeBudget(Rig rig, List<Track> tracks) {
            bytes = 4096L + 1024L * rig.bones().size();
            for (Track track : tracks) {
                keys += track.keys().size();
                bytes += 512L + 256L * track.keys().size();
            }
            metadata(0);
        }
        void metadata(long amount) {
            if (amount > Animations.MAX_CLIP_DECODED_BYTES - bytes)
                throw new IllegalArgumentException("Compact decoded memory budget");
            bytes += amount;
        }
        int remainingKeys() {
            return (int) Math.min(Animations.MAX_PACKED_SCALAR_KEYS - keys,
                    (Animations.MAX_CLIP_DECODED_BYTES - bytes) / 24L);
        }
        void curve(int count) {
            // Reserve the track header and all payload before the scratch/copy allocation.
            if (count > remainingKeys()) throw new IllegalArgumentException("Compact decoded key budget");
            metadata(512L + 24L * count);
            keys += count;
        }
    }
    private static List<ScalarTrack> compactCurves(DataInputStream in,CompactDecodeBudget budget,int trackLimit,boolean sparseTangents)throws IOException{
        int count=in.readUnsignedShort();if(count>trackLimit)throw new IllegalArgumentException("Compact time vector count");var times=new ArrayList<double[]>();int timeCount=0;
        for(int i=0;i<count;i++){
            int length=in.readUnsignedShort();
            if(length<1||length>Animations.MAX_COMPACT_TRACK_KEYS||(timeCount+=length)>budget.remainingKeys()||length>in.available()/8)throw new IllegalArgumentException("Compact time vector budget");
            double[] vector=new double[length];double previous=-1;
            for(int k=0;k<length;k++){double t=in.readDouble();if(!Double.isFinite(t)||t<0||t>Animations.MAX_DURATION||t<=previous||previous>=0&&t-previous<1e-6)throw new IllegalArgumentException("Compact time order");vector[k]=t;previous=t;}
            times.add(vector);
        }
        int tracks=in.readUnsignedShort();if(tracks>trackLimit)throw new IllegalArgumentException("Compact track count");var curves=new ArrayList<ScalarTrack>();
        for(int i=0;i<tracks;i++){
            String target=in.readUTF();var unit=value(in,ScalarUnit.values());var interpolation=value(in,CurveInterpolation.values());int index=in.readUnsignedShort(),flags=in.readUnsignedByte();
            if(index>=times.size()||flags>(sparseTangents?5:3))throw new IllegalArgumentException("Compact curve header");
            double[] ts=times.get(index);
            // Every alias is charged in the same ledger, including prior direct curves,
            // transforms and program metadata. No oversized key array is allocated first.
            budget.curve(ts.length);
            byte[] mask=null;
            int tangentCount=(flags&2)!=0?ts.length:0;
            if((flags&4)!=0) {
                int maskBytes=(ts.length+7)/8;
                if(maskBytes>in.available())throw new IllegalArgumentException("Compact tangent mask");
                mask=in.readNBytes(maskBytes);
                if(ts.length%8!=0&&(Byte.toUnsignedInt(mask[maskBytes-1])>>>ts.length%8)!=0)
                    throw new IllegalArgumentException("Compact tangent mask padding");
                for(byte bits:mask)tangentCount+=Integer.bitCount(Byte.toUnsignedInt(bits));
            }
            long payload=(long)ts.length*((flags&1)!=0?4:8)+8L*tangentCount;
            if(payload>in.available())throw new IllegalArgumentException("Compact key payload");
            double[] keys=new double[ts.length*3];
            for(int k=0;k<ts.length;k++){
                keys[k*3]=ts[k];keys[k*3+1]=(flags&1)!=0?in.readFloat():in.readDouble();
                keys[k*3+2]=(flags&2)!=0||mask!=null&&(mask[k/8]&(1<<(k%8)))!=0?in.readDouble():0;
            }
            curves.add(ScalarTrack.fromPacked(target,unit,interpolation,keys));
        }
        return curves;
    }

    private static void sampledCurves(DataOutputStream out,List<ScalarTrack> curves)throws IOException{
        out.writeByte(curves.size());for(var curve:curves){out.writeUTF(curve.target());out.writeByte(curve.unit().ordinal());out.writeByte(curve.interpolation().ordinal());out.writeShort(curve.keyCount());for(int k=0;k<curve.keyCount();k++){out.writeDouble(curve.keyTime(k));out.writeDouble(curve.keyValue(k));out.writeDouble(curve.keyTangent(k));}}
    }
    private static List<ScalarTrack> sampledCurves(DataInputStream in,int total)throws IOException{
        int count=in.readUnsignedByte();if(count<1||count>128)throw new IllegalArgumentException("Sampled curve count");var curves=new ArrayList<ScalarTrack>();
        for(int c=0;c<count;c++){
            String target=in.readUTF();var unit=value(in,ScalarUnit.values());var interpolation=value(in,CurveInterpolation.values());int keys=in.readUnsignedShort();
            if(keys<1||(total+=keys)>Animations.MAX_KEYS||keys>in.available()/24)throw new IllegalArgumentException("Sampled curve key budget");
            double[] frames=new double[keys*3];for(int k=0;k<frames.length;k++)frames[k]=in.readDouble();
            curves.add(ScalarTrack.fromPacked(target,unit,interpolation,frames));
        }
        return curves;
    }

    private static void session(
            DataOutputStream out,
            Actor actor,
            UUID session,
            UUID source,
            boolean initial,
            Layer layer,
            long started,
            long sampled)
            throws IOException {
        uuid(out, actor.id);
        out.writeLong(actor.generation);
        out.writeByte(actor.kind.ordinal());
        out.writeUTF(actor.binding.world());
        out.writeInt(actor.binding.entityId());
        uuid(out, actor.binding.entityUuid());
        out.writeLong(actor.binding.modelGeneration());
        out.writeUTF(actor.binding.previewNode());
        uuid(out, session);
        uuid(out, source);
        out.writeBoolean(initial);
        out.writeUTF(layer.id());
        out.writeShort(layer.priority());
        out.writeByte(layer.blend().ordinal());
        out.writeFloat(layer.weight());
        out.writeShort(layer.fadeInMs());
        out.writeShort(layer.fadeOutMs());
        out.writeByte(layer.mask().size());
        for (var entry : new TreeMap<>(layer.mask()).entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeByte(bits(entry.getValue()));
        }
        out.writeLong(started);
        out.writeLong(sampled);
    }

    private static Layer layer(DataInputStream in) throws IOException {
        String name = in.readUTF();
        int priority = in.readShort();
        Blend blend = value(in, Blend.values());
        float weight = in.readFloat();
        int fadeIn = in.readUnsignedShort(), fadeOut = in.readUnsignedShort(), count = size(in);
        var mask = new HashMap<String, Set<Channel>>();
        for (int i = 0; i < count; i++)
            if (mask.put(in.readUTF(), channels(in)) != null)
                throw new IllegalArgumentException("Duplicate mask bone");
        return new Layer(name, priority, blend, weight, mask, fadeIn, fadeOut);
    }

    private static void transform(DataOutputStream out, Transform value) throws IOException {
        out.writeByte(bits(value.channels()));
        if (value.translation() != null) vector(out, value.translation());
        if (value.rotation() != null) {
            out.writeFloat(value.rotation().x());
            out.writeFloat(value.rotation().y());
            out.writeFloat(value.rotation().z());
            out.writeFloat(value.rotation().w());
        }
        if (value.scale() != null) vector(out, value.scale());
        if (value.visible() != null) out.writeBoolean(value.visible());
        if (value.bend() != null) out.writeFloat(value.bend());
    }

    private static Transform transform(DataInputStream in) throws IOException {
        var channels = channels(in);
        return new Transform(
                channels.contains(Channel.TRANSLATION) ? vector(in) : null,
                channels.contains(Channel.ROTATION)
                        ? new Quaternion(
                                in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat())
                        : null,
                channels.contains(Channel.SCALE) ? vector(in) : null,
                channels.contains(Channel.VISIBILITY) ? in.readBoolean() : null,
                channels.contains(Channel.BEND) ? in.readFloat() : null);
    }

    private static int bits(Set<Channel> channels) {
        int bits = 0;
        for (Channel channel : channels) bits |= 1 << channel.ordinal();
        return bits;
    }

    private static Set<Channel> channels(DataInputStream in) throws IOException {
        int mask = in.readUnsignedByte();
        if ((mask >>> Channel.values().length) != 0)
            throw new IllegalArgumentException("Unknown animation channel");
        var set = EnumSet.noneOf(Channel.class);
        for (Channel channel : Channel.values())
            if ((mask & (1 << channel.ordinal())) != 0) set.add(channel);
        return set;
    }

    private static int size(DataInputStream in) throws IOException {
        int count = in.readUnsignedByte();
        if (count > Animations.MAX_BONES) throw new IllegalArgumentException("Too many bones");
        return count;
    }

    private static <T> T value(DataInputStream in, T[] values) throws IOException {
        int index = in.readUnsignedByte();
        if (index >= values.length) throw new IllegalArgumentException("Unknown animation enum");
        return values[index];
    }

    private static void vector(DataOutputStream out, Vector v) throws IOException {
        out.writeFloat(v.x());
        out.writeFloat(v.y());
        out.writeFloat(v.z());
    }

    private static Vector vector(DataInputStream in) throws IOException {
        return new Vector(in.readFloat(), in.readFloat(), in.readFloat());
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    private interface Reader<T> {
        T read(DataInputStream in) throws IOException;
    }

    private static byte[] writeBoundedClip(Writer writer) {
        try {
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(new OutputStream() {
                private int count;
                private void reserve(int amount) {
                    if(amount>ASSET_BYTES-count)throw new IllegalArgumentException("Clip bytes limit");
                    count+=amount;
                }
                @Override public void write(int value){reserve(1);bytes.write(value);}
                @Override public void write(byte[] data,int offset,int length){
                    Objects.checkFromIndexSize(offset,length,data.length);reserve(length);bytes.write(data,offset,length);
                }
            })) {writer.write(out);}
            return bytes.toByteArray();
        } catch(IOException error){throw new UncheckedIOException(error);}
    }

    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                writer.write(out);
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static <T> T read(byte[] bytes, Reader<T> reader) {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T result = reader.read(in);
            if (in.available() != 0) throw new IllegalArgumentException("Trailing animation bytes");
            return result;
        } catch (IOException e) {
            throw new IllegalArgumentException("Malformed animation payload", e);
        }
    }
}
