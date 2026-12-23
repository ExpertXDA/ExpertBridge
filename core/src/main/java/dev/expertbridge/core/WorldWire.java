package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;

/** A complete logical frame is committed only after all bounded fragments pass the hash check. */
public final class WorldWire {
    public static final int CHUNK_BYTES = 30_000, MAX_CHUNKS = 16;
    public static final String PROGRAM_RETIREMENT = "expertbridge:world/program-retirement-v1";
    public static final String PROGRAM_CACHE = "expertbridge:world/program-cache-v1";
    private static final int MAX_PROGRAM_HASHES = 256;
    public static final String BLOCK_MODELS = "expertbridge:world/block-models-v1";
    public static final String BLOCK_MODEL_RESIDENCY = "expertbridge:world/block-model-residency-v1";
    public static final String BLOCK_ANIMATIONS = "expertbridge:world/block-animation-v1";
    public static final String BLOCK_DETAILS = "expertbridge:world/block-details-v1";
    public static final String BLOCK_FRAME_PALETTE = "expertbridge:world/block-frame-palette-v1";
    public static final String FRAGMENT_CLOCK = "expertbridge:world/fragment-clock-v1";
    private static final int CLOCKED_FRAGMENT = 13;
    private WorldWire() {}
    public enum Kind { FRAME, PROGRAM, STATE }
    public sealed interface Message permits Fragment, Feedback, Clear, Stop, Lease, Clock, Fault, Request, Camera,
            ForgetProgram, ProgramInventory, ProgramCachePlan, ProgramCacheAck {}
    public record ProgramInventory(List<String> hashes) implements Message {
        public ProgramInventory { hashes = checkedHashes(hashes); }
    }
    public record ProgramCachePlan(long ticket, List<String> hashes) implements Message {
        public ProgramCachePlan {
            if (ticket < 1) throw new IllegalArgumentException("World program cache ticket");
            hashes = checkedHashes(hashes);
        }
    }
    public record ProgramCacheAck(long ticket, List<String> hashes) implements Message {
        public ProgramCacheAck {
            if (ticket < 1) throw new IllegalArgumentException("World program cache ticket");
            hashes = checkedHashes(hashes);
        }
    }

    private static List<String> checkedHashes(List<String> hashes) {
        if (hashes.size() > MAX_PROGRAM_HASHES) throw new IllegalArgumentException("World program hash count");
        var unique = new HashSet<String>();
        for (String hash : hashes) {
            AnimationWire.checkedHash(hash);
            if (!unique.add(hash)) throw new IllegalArgumentException("Duplicate World program hash");
        }
        return List.copyOf(hashes);
    }
    public record Envelope(long epoch, long sequence, long sentMillis, Message message, long sourceTickMillis) {
        public Envelope(long epoch, long sequence, long sentMillis, Message message) {
            this(epoch, sequence, sentMillis, message, -1);
        }

        public Envelope {
            if (sequence < 1 || sentMillis < 0) throw new IllegalArgumentException("World envelope clock");
            if (sourceTickMillis < -1 || sourceTickMillis >= 0 && !(message instanceof Fragment))
                throw new IllegalArgumentException("World fragment clock");
            Objects.requireNonNull(message);
        }
    }
    public record Fragment(long ticket, Kind kind, int index, int count, int totalBytes,
                           String hash, byte[] bytes) implements Message {
        public Fragment {
            Objects.requireNonNull(kind); AnimationWire.checkedHash(hash);
            if (ticket < 1 || totalBytes < 1 || totalBytes > WorldVisuals.MAX_FRAME_BYTES
                    || count != (totalBytes + CHUNK_BYTES - 1) / CHUNK_BYTES || count > MAX_CHUNKS
                    || index < 0 || index >= count
                    || bytes.length != Math.min(CHUNK_BYTES, totalBytes - index * CHUNK_BYTES))
                throw new IllegalArgumentException("World fragment bounds");
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    public record Feedback(long ticket, ActionId program, String hash, boolean accepted, String reason)
            implements Message {
        public Feedback {
            if (ticket < 1) throw new IllegalArgumentException("World feedback ticket");
            if (program != null) AnimationWire.checkedHash(hash);
            else if (!hash.isEmpty()) throw new IllegalArgumentException("Unexpected frame hash");
            if (reason.length() > 128) throw new IllegalArgumentException("Feedback reason limit");
        }
    }
    public record Clear(UUID scope) implements Message { public Clear { Objects.requireNonNull(scope); } }
    public record Stop(UUID instance) implements Message { public Stop { Objects.requireNonNull(instance); } }
    public record ForgetProgram(ActionId program, String hash) implements Message {
        public ForgetProgram {
            Objects.requireNonNull(program);
            AnimationWire.checkedHash(hash);
        }
    }
    public record Lease(List<UUID> scopes, int timeoutMillis) implements Message {
        static final int MAX_SCOPES = 256;

        public Lease {
            scopes = List.copyOf(scopes);
            if (scopes.isEmpty() || scopes.size() > MAX_SCOPES || scopes.stream().distinct().count() != scopes.size()
                    || timeoutMillis < 1000 || timeoutMillis > 30_000) throw new IllegalArgumentException("World lease bounds");
        }
    }
    public record Clock(long tickMillis) implements Message {
        public Clock { if (tickMillis < 0) throw new IllegalArgumentException("World tick clock"); }
    }
    public record Fault(UUID scope,long generation,String reason) implements Message {
        public Fault { Objects.requireNonNull(scope);Objects.requireNonNull(reason);
            if(generation<1||reason.length()>128)throw new IllegalArgumentException("World fault bounds"); }
    }
    public record Camera(boolean firstPerson) implements Message {}
    public record Request(UUID scope) implements Message { public Request {Objects.requireNonNull(scope);} }

    public static List<Fragment> fragments(long ticket, Kind kind, Object object) {
        byte[] payload = WorldCodec.encode(object);
        return fragments(ticket, kind, payload, WorldCodec.hash(payload));
    }

    static List<Fragment> blockFrameFragments(long ticket, WorldVisuals.Frame frame) {
        var compact = BlockFrameCodec.encode(frame);
        return compact == null ? fragments(ticket, Kind.FRAME, frame)
                : fragments(ticket, Kind.FRAME, compact, WorldCodec.hash(compact));
    }

    static List<Fragment> fragments(long ticket, Kind kind, byte[] payload, String hash) {
        if (payload.length == 0 || payload.length > WorldVisuals.MAX_FRAME_BYTES)
            throw new IllegalArgumentException("World fragment bounds");
        int count = (payload.length + CHUNK_BYTES - 1) / CHUNK_BYTES;
        List<Fragment> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) result.add(new Fragment(ticket, kind, i, count, payload.length,
                hash, Arrays.copyOfRange(payload, i * CHUNK_BYTES, Math.min(payload.length, (i + 1) * CHUNK_BYTES))));
        return List.copyOf(result);
    }

    public static byte[] encode(Envelope frame) {
        try {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
            out.writeByte(WorldVisuals.VERSION); out.writeLong(frame.epoch()); out.writeLong(frame.sequence()); out.writeLong(frame.sentMillis());
            if (frame.message() instanceof Fragment p) {
                out.writeByte(frame.sourceTickMillis() < 0 ? 0 : CLOCKED_FRAGMENT);
                if (frame.sourceTickMillis() >= 0) out.writeLong(frame.sourceTickMillis());
                out.writeLong(p.ticket()); out.writeByte(p.kind().ordinal());
                out.writeByte(p.index()); out.writeByte(p.count()); out.writeInt(p.totalBytes());
                out.writeUTF(p.hash()); out.writeShort(p.bytes.length); out.write(p.bytes);
            } else if (frame.message() instanceof Feedback p) {
                out.writeByte(1); out.writeLong(p.ticket()); out.writeBoolean(p.program() != null);
                if (p.program() != null) { out.writeUTF(p.program().value()); out.writeUTF(p.hash()); }
                out.writeBoolean(p.accepted()); out.writeUTF(p.reason());
            } else if (frame.message() instanceof Clear p) { out.writeByte(2); uuid(out, p.scope()); }
            else if (frame.message() instanceof Stop p) { out.writeByte(3); uuid(out, p.instance()); }
            else if (frame.message() instanceof Lease p) {
                out.writeByte(4); out.writeShort(p.scopes().size());
                for (UUID id : p.scopes()) uuid(out,id);
                out.writeInt(p.timeoutMillis());
            } else if (frame.message() instanceof Clock p) { out.writeByte(5); out.writeLong(p.tickMillis()); }
            else if(frame.message() instanceof Fault p){out.writeByte(6);uuid(out,p.scope());out.writeLong(p.generation());out.writeUTF(p.reason());}
            else if(frame.message() instanceof Request p){out.writeByte(7);uuid(out,p.scope());}
            else if(frame.message() instanceof Camera p){out.writeByte(8);out.writeBoolean(p.firstPerson());}
            else if(frame.message() instanceof ForgetProgram p){out.writeByte(9);out.writeUTF(p.program().value());out.writeUTF(p.hash());}
            else if (frame.message() instanceof ProgramInventory p) { out.writeByte(10); hashes(out, p.hashes()); }
            else if (frame.message() instanceof ProgramCachePlan p) { out.writeByte(11); out.writeLong(p.ticket()); hashes(out, p.hashes()); }
            else if (frame.message() instanceof ProgramCacheAck p) { out.writeByte(12); out.writeLong(p.ticket()); hashes(out, p.hashes()); }
            out.flush();
            if (bytes.size() > Wire.MAX_BYTES - 8) throw new IllegalArgumentException("World packet size");
            return bytes.toByteArray();
        } catch (IOException impossible) { throw new IllegalArgumentException(impossible); }
    }

    public static Envelope decode(byte[] bytes) {
        if (bytes.length > Wire.MAX_BYTES - 8) throw new IllegalArgumentException("World packet size");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readUnsignedByte() != WorldVisuals.VERSION) throw new IllegalArgumentException("World schema");
            long epoch = in.readLong(), sequence = in.readLong(), sent = in.readLong();
            int type = in.readUnsignedByte();
            long sourceTick = type == CLOCKED_FRAGMENT ? in.readLong() : -1;
            if (type == CLOCKED_FRAGMENT && sourceTick < 0)
                throw new IllegalArgumentException("World fragment clock");
            Message message = switch (type) {
                case 0, CLOCKED_FRAGMENT -> {
                    long ticket = in.readLong(); int kind = in.readUnsignedByte();
                    if (kind >= Kind.values().length) throw new IllegalArgumentException("World payload kind");
                    int index = in.readUnsignedByte(), count = in.readUnsignedByte(), size = in.readInt();
                    String hash = in.readUTF(); int length = in.readUnsignedShort();
                    if (length > CHUNK_BYTES || length > in.available()) throw new IllegalArgumentException("World chunk length");
                    yield new Fragment(ticket, Kind.values()[kind], index, count, size, hash, in.readNBytes(length));
                }
                case 1 -> {
                    long ticket = in.readLong(); boolean program = in.readBoolean();
                    ActionId id = program ? new ActionId(in.readUTF()) : null;
                    String hash = program ? in.readUTF() : "";
                    yield new Feedback(ticket, id, hash, in.readBoolean(), in.readUTF());
                }
                case 2 -> new Clear(uuid(in));
                case 3 -> new Stop(uuid(in));
                case 4 -> {
                    int count = in.readUnsignedShort();
                    if (count > Lease.MAX_SCOPES) throw new IllegalArgumentException("World lease list");
                    List<UUID> ids = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) ids.add(uuid(in));
                    yield new Lease(ids, in.readInt());
                }
                case 5 -> new Clock(in.readLong());
                case 6 -> new Fault(uuid(in),in.readLong(),in.readUTF());
                case 7 -> new Request(uuid(in));
                case 8 -> new Camera(in.readBoolean());
                case 9 -> new ForgetProgram(new ActionId(in.readUTF()),in.readUTF());
                case 10 -> new ProgramInventory(hashes(in));
                case 11 -> new ProgramCachePlan(in.readLong(), hashes(in));
                case 12 -> new ProgramCacheAck(in.readLong(), hashes(in));
                default -> throw new IllegalArgumentException("World message type");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing world packet bytes");
            return new Envelope(epoch, sequence, sent, message, sourceTick);
        } catch (IOException invalid) { throw new IllegalArgumentException("World packet truncated", invalid); }
    }

    private static void hashes(DataOutputStream out, List<String> hashes) throws IOException {
        out.writeShort(hashes.size());
        for (String hash : hashes) out.writeUTF(hash);
    }

    private static List<String> hashes(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        if (count > MAX_PROGRAM_HASHES || count * 66 > in.available())
            throw new IllegalArgumentException("World program hash count");
        var hashes = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) hashes.add(in.readUTF());
        return hashes;
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException { out.writeLong(id.getMostSignificantBits()); out.writeLong(id.getLeastSignificantBits()); }
    private static UUID uuid(DataInputStream in) throws IOException { return new UUID(in.readLong(),in.readLong()); }
}
