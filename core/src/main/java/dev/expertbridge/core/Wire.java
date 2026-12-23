package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded binary v1. One frame per plugin/custom payload; no commands or key/text stream. */
public final class Wire {
    public static final String CHANNEL = "expertbridge:main";
    public static final String CONFIGURED_PACK_CHANNEL = "expertbridge:optional_pack_v1";
    public static final int PROTOCOL = 1, MAX_BYTES = 32700, MAX_ACTIONS = 128;

    public sealed interface Packet
            permits Hello,
                    Welcome,
                    Consent,
                    Manifest,
                    Ack,
                    Input,
                    Reset,
                    Held,
                    Probe,
                    Contexts,
                    VisualFeatures,
                    VisualData,
                    VisualBatch,
                    VisualResync,
                    UiFeatures,
                    UiChunk,
                    UiClose,
                    UiAction,
                    UiReady,
                    UiResult,
                    UiInventoryOpen,
                    UiInventoryClose,
                    AnimationFeatures,
                    AnimationData,
                    AnimationAssetReady,
                    AnimationRefresh,
                    VisualAssetReady,
                    VisualReadyBatch,
                    WorldFeatures,
                    WorldData,
                    AudioBankReady,
                    AudioBankRequest, VisualCryptoOffer, VisualCryptoAccept, VisualEncrypted, ResourceReady, ResourceBusy, CameraData, AvatarData, AvatarContactData, ActorControlData, AvatarConstraintData, SceneMediaData, FreeTouchData, ClientNoticeData, ActorCollisionData, SceneButtonData, ActionPickData, PhysicsData, ResourceCatalog, PackExpectation, NativePackBatch, CinematicData {}

    public record CinematicData(byte[] payload) implements Packet {
        public CinematicData {
            Objects.requireNonNull(payload);
            if (payload.length > CinematicWire.MAX_BYTES) throw new IllegalArgumentException("Cinematic payload");
            payload = payload.clone();
        }
        @Override public byte[] payload() { return payload.clone(); }
    }

    public record PackExpectation(long epoch, UUID id) implements Packet {
        public PackExpectation {
            if (epoch <= 0) throw new IllegalArgumentException("Invalid pack expectation epoch");
            Objects.requireNonNull(id);
        }
    }

    public record NativePackBatch(long epoch, List<UUID> packs) implements Packet {
        static final int MAX_PACKS = 32;

        public NativePackBatch {
            if (epoch <= 0 || packs.isEmpty() || packs.size() > MAX_PACKS)
                throw new IllegalArgumentException("Invalid vanilla pack batch");
            packs = List.copyOf(packs);
            if (new HashSet<>(packs).size() != packs.size())
                throw new IllegalArgumentException("Duplicate vanilla pack batch member");
        }
    }

    public record ResourceCatalog(long epoch, String namespace, String hash, int status) implements Packet {
        public static final int CAPABILITY = 0;
        public static final int READY = 1;
        public static final int REJECTED = 2;
        public static final int PREPARE = 3;
        public static final int INITIAL_OPEN = 4;
        public static final int INITIAL_SEALED = 5;
        public static final int NATIVE_PACK_BATCHES = 6;
        public static final int VISUAL_READY_BATCHES = 7;

        public ResourceCatalog {
            if (status == CAPABILITY || status == INITIAL_OPEN || status == INITIAL_SEALED
                    || status == NATIVE_PACK_BATCHES || status == VISUAL_READY_BATCHES) {
                if (!namespace.isEmpty() || !hash.isEmpty()) throw new IllegalArgumentException("Catalog capability frame");
            } else {
                if (status != READY && status != REJECTED && status != PREPARE) throw new IllegalArgumentException("Catalog state");
                new ResourceReady(epoch, namespace, hash, status == READY);
            }
        }
    }

    public record PhysicsData(byte[] payload) implements Packet {
        public PhysicsData {
            if (payload.length > PhysicsWire.MAX_BYTES) throw new IllegalArgumentException("Physics payload bound");
            payload = payload.clone();
        }
        @Override public byte[] payload() { return payload.clone(); }
    }

    public record ActionPickData(byte[] payload) implements Packet{public ActionPickData{Objects.requireNonNull(payload);if(payload.length>ActionPickWire.MAX_PACKET)throw new IllegalArgumentException("Action pick bound");payload=payload.clone();}public byte[] payload(){return payload.clone();}}
    public record SceneButtonData(byte[] payload) implements Packet {public SceneButtonData{Objects.requireNonNull(payload);if(payload.length>SceneButtonWire.MAX_PACKET)throw new IllegalArgumentException("Buttons bound");payload=payload.clone();}public byte[] payload(){return payload.clone();}}
    public record ActorCollisionData(byte[] payload) implements Packet {public ActorCollisionData {Objects.requireNonNull(payload);if(payload.length>ActorCollisionWire.MAX_PACKET)throw new IllegalArgumentException("Collision payload");payload=payload.clone();}public byte[] payload(){return payload.clone();}}
    public record ClientNoticeData(byte[] payload) implements Packet {
        public ClientNoticeData { Objects.requireNonNull(payload); if(payload.length > ClientNoticeWire.MAX_PACKET) throw new IllegalArgumentException("Notice payload bound"); payload = payload.clone(); }
        @Override public byte[] payload() { return payload.clone(); }
    }

    public record FreeTouchData(byte[] payload) implements Packet {
        public FreeTouchData {if(payload.length>FreeTouchWire.MAX_PACKET)throw new IllegalArgumentException("Free touch bound");payload=payload.clone();}
        @Override public byte[] payload(){return payload.clone();}
    }
    public record ActorControlData(byte[] payload) implements Packet {
        public ActorControlData { if(payload.length>ActorControlWire.MAX_PACKET)throw new IllegalArgumentException("ActorControl payload limit");payload=payload.clone(); }
        @Override public byte[] payload(){return payload.clone();}
    }

    public record SceneMediaData(byte[] payload) implements Packet {
        public SceneMediaData { if(payload.length>SceneMediaWire.MAX_PACKET)throw new IllegalArgumentException("Media payload limit");payload=payload.clone(); }
        @Override public byte[] payload(){return payload.clone();}
    }
    public record AvatarConstraintData(byte[] payload) implements Packet {
        public AvatarConstraintData { if(payload.length>AvatarConstraintWire.MAX_PACKET)throw new IllegalArgumentException("Peer payload limit");payload=payload.clone(); }
        @Override public byte[] payload(){return payload.clone();}
    }
    public record AvatarContactData(byte[] payload) implements Packet {
        public AvatarContactData { if(payload.length>AvatarContactWire.MAX_PACKET) throw new IllegalArgumentException("Contact payload limit"); payload=payload.clone(); }
        @Override public byte[] payload(){return payload.clone();}
    }

    public record AvatarData(byte[] payload) implements Packet {
        public AvatarData { if(payload.length>AvatarWire.MAX_PACKET) throw new IllegalArgumentException("Avatar payload limit"); payload=payload.clone(); }
        @Override public byte[] payload(){ return payload.clone(); }
    }

    public record CameraData(byte[] payload) implements Packet {
        public CameraData { if(payload.length>384) throw new IllegalArgumentException("Camera payload limit"); payload=payload.clone(); }
        @Override public byte[] payload() { return payload.clone(); }
    }

    public record VisualCryptoOffer(long epoch, byte[] publicKey) implements Packet {
        public VisualCryptoOffer { publicKey = checkedPublicKey(publicKey); }
        @Override public byte[] publicKey() { return publicKey.clone(); }
    }
    public record VisualCryptoAccept(long epoch, byte[] publicKey) implements Packet {
        public VisualCryptoAccept { publicKey = checkedPublicKey(publicKey); }
        @Override public byte[] publicKey() { return publicKey.clone(); }
    }
    public record VisualEncrypted(long epoch, byte[] bytes) implements Packet {
        public VisualEncrypted {
            Objects.requireNonNull(bytes);
            if (bytes.length < 36 || bytes.length > MAX_BYTES - 11) throw new IllegalArgumentException("Encrypted payload limit");
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    private static byte[] checkedPublicKey(byte[] key) {
        Objects.requireNonNull(key);
        if (key.length < 32 || key.length > 128) throw new IllegalArgumentException("Public key length");
        return key.clone();
    }
    public record ResourceBusy(long epoch, String namespace, String hash) implements Packet {
        public ResourceBusy { new ResourceReady(epoch, namespace, hash, false); }
    }
    public record ResourceReady(long epoch, String namespace, String hash, boolean ready) implements Packet {
        public ResourceReady {
            if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) throw new IllegalArgumentException("Namespace");
            AnimationWire.checkedHash(hash);
        }
    }
    public record AudioBankRequest(long epoch) implements Packet {}

    public record AudioBankReady(long epoch, Visuals.AudioBank bank, boolean ready) implements Packet {
        public AudioBankReady { Objects.requireNonNull(bank); }
    }

    public record WorldFeatures(long epoch, int version, String nativeFormat) implements Packet {
        public WorldFeatures {
            if (version < 1 || nativeFormat == null || nativeFormat.length() > 64)
                throw new IllegalArgumentException("World features");
        }
    }

    public record WorldData(byte[] payload) implements Packet {
        public WorldData {
            if (payload.length > MAX_BYTES - 8) throw new IllegalArgumentException("World payload limit");
            payload = payload.clone();
        }
        @Override public byte[] payload() { return payload.clone(); }
    }

    public record VisualAssetReady(long epoch, ActionId asset, String hash, long request,
                                   boolean ready) implements Packet {
        public VisualAssetReady {
            Objects.requireNonNull(asset);
            AnimationWire.checkedHash(hash);
            if (request < 1) throw new IllegalArgumentException("Visual ready request");
        }
    }

    public record VisualReadyBatch(long epoch, List<VisualAssetReady> entries) implements Packet {
        public static final int MAX_ENTRIES = 16;

        public VisualReadyBatch {
            if (epoch <= 0 || entries.isEmpty() || entries.size() > MAX_ENTRIES)
                throw new IllegalArgumentException("Visual readiness batch size or epoch");
            entries = List.copyOf(entries);
            var assets = new HashSet<ActionId>();
            for (var entry : entries) {
                if (entry.epoch() != epoch || !assets.add(entry.asset()))
                    throw new IllegalArgumentException("Invalid readiness batch entry");
            }
        }
    }

    /** Ordered visual frames, bounded to one transport payload. */
    public record VisualBatch(List<byte[]> frames) implements Packet {
        public VisualBatch {
            Objects.requireNonNull(frames);
            if (frames.isEmpty() || frames.size() > 128) throw new IllegalArgumentException("Visual batch count");
            int size = 3;
            var copy = new ArrayList<byte[]>(frames.size());
            for (byte[] frame : frames) {
                Objects.requireNonNull(frame);
                if (frame.length == 0 || frame.length > MAX_BYTES - 8)
                    throw new IllegalArgumentException("Visual batch frame length");
                size += 2 + frame.length;
                if (size > MAX_BYTES) throw new IllegalArgumentException("Visual batch length");
                copy.add(frame.clone());
            }
            frames = List.copyOf(copy);
        }
        @Override public List<byte[]> frames() { return frames.stream().map(byte[]::clone).toList(); }
    }

    public record AnimationRefresh(long epoch) implements Packet {}

    public record AnimationAssetReady(long epoch, String hash, boolean ready) implements Packet {
        public AnimationAssetReady {
            AnimationWire.checkedHash(hash);
        }
    }

    public record AnimationFeatures(long epoch, int schema) implements Packet {}

    public record AnimationData(long epoch, long sequence, byte[] bytes) implements Packet {
        public AnimationData {
            if (sequence < 1 || bytes.length > MAX_BYTES - 32)
                throw new IllegalArgumentException("Animation frame bounds");
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    public record UiInventoryOpen(long epoch, UUID context) implements Packet {}

    public record UiInventoryClose(long epoch, UUID context) implements Packet {}

    public record UiReady(long epoch, UUID session, long revision) implements Packet {}

    public record UiResult(
            long epoch, UUID session, long revision, long sequence, Uis.Outcome outcome,
            Uis.DraftReply draftReply) implements Packet {
        public UiResult(long epoch, UUID session, long revision, long sequence, Uis.Outcome outcome) {
            this(epoch, session, revision, sequence, outcome, null);
        }
    }

    public record UiFeatures(long epoch, int schema) implements Packet {}

    public record UiChunk(
            long epoch, UUID session, long revision, int index, int total, byte[] bytes)
            implements Packet {
        public UiChunk {
            bytes = bytes.clone();
            if (bytes.length > 24576
                    || index < 0
                    || total < 1
                    || total > 22
                    || index >= total
                    || revision < 1) throw new IllegalArgumentException("UI chunk limits");
        }

        public byte[] bytes() {
            return bytes.clone();
        }
    }

    public record UiClose(long epoch, UUID session) implements Packet {}

    public record UiAction(
            long epoch, UUID session, long revision, long sequence, String key, String value)
            implements Packet {}

    public record VisualFeatures(long epoch, int version) implements Packet {}

    public record VisualData(byte[] payload) implements Packet {
        public VisualData {
            payload = payload.clone();
            if (payload.length > MAX_BYTES - 8)
                throw new IllegalArgumentException("Visual payload limit");
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    public record VisualResync(long epoch) implements Packet {}

    public record Contexts(long epoch, List<InputContext> contexts) implements Packet {
        public Contexts {
            contexts = List.copyOf(contexts);
            if (contexts.size() > 16) throw new IllegalArgumentException("Too many contexts");
        }
    }

    public record Hello(int protocol, String version) implements Packet {}

    public record Welcome(long epoch, String network, String server) implements Packet {
        public Welcome {
            identity(network);
            identity(server);
        }
    }

    public static void identity(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 128
                || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid network/backend identity");
    }

    public record Consent(long epoch, boolean allowed) implements Packet {}

    public record Manifest(
            long epoch,
            long revision,
            boolean snapshot,
            List<ActionDefinition> upserts,
            List<ActionId> removes)
            implements Packet {
        public Manifest {
            upserts = List.copyOf(upserts);
            removes = List.copyOf(removes);
        }
    }

    public record Ack(long epoch, long revision) implements Packet {}

    public record Input(long epoch, long sequence, ActionId action, EventType type)
            implements Packet {}

    public record Reset(long epoch) implements Packet {}

    public record Probe() implements Packet {}

    public record Held(long epoch, List<ActionId> actions) implements Packet {
        public Held {
            actions = List.copyOf(actions);
        }
    }

    public static byte[] encode(Packet packet) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            if (packet instanceof Hello p) {
                out.writeByte(0);
                out.writeInt(p.protocol);
                str(out, p.version, 64);
            } else if (packet instanceof Welcome p) {
                out.writeByte(1);
                out.writeLong(p.epoch);
                str(out, p.network, 128);
                str(out, p.server, 128);
            } else if (packet instanceof Consent p) {
                out.writeByte(2);
                out.writeLong(p.epoch);
                out.writeBoolean(p.allowed);
            } else if (packet instanceof Manifest p) {
                out.writeByte(3);
                out.writeLong(p.epoch);
                out.writeLong(p.revision);
                out.writeBoolean(p.snapshot);
                count(out, p.upserts.size());
                for (var a : p.upserts) action(out, a);
                count(out, p.removes.size());
                for (var id : p.removes) str(out, id.value(), 128);
            } else if (packet instanceof Ack p) {
                out.writeByte(4);
                out.writeLong(p.epoch);
                out.writeLong(p.revision);
            } else if (packet instanceof Input p) {
                out.writeByte(5);
                out.writeLong(p.epoch);
                out.writeLong(p.sequence);
                str(out, p.action.value(), 128);
                out.writeByte(p.type.ordinal());
            } else if (packet instanceof Reset p) {
                out.writeByte(6);
                out.writeLong(p.epoch);
            }
            if (packet instanceof Held p) {
                out.writeByte(7);
                out.writeLong(p.epoch);
                count(out, p.actions.size());
                for (var id : p.actions) str(out, id.value(), 128);
            }
            if (packet instanceof Probe) {
                out.writeByte(8);
            }
            if (packet instanceof Contexts p) {
                out.writeByte(9);
                out.writeLong(p.epoch());
                count(out, p.contexts().size());
                for (var c : p.contexts()) {
                    str(out, c.id().value(), 128);
                    ids(out, c.modes());
                    ids(out, c.commands());
                    str(out, c.scrollMode().value(), 128);
                    str(out, c.scrollUp().value(), 128);
                    str(out, c.scrollDown().value(), 128);
                    str(out, c.chatHold().value(), 128);
                    count(out, c.shiftCommands().size());
                    for (var e : new TreeMap<>(c.shiftCommands()).entrySet()) {
                        str(out, e.getKey().value(), 128);
                        str(out, e.getValue().value(), 128);
                    }
                }
            }
            if (packet instanceof ActorControlData p) { out.writeByte(39); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof PhysicsData p) { out.writeByte(47); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof ResourceCatalog p) { out.writeByte(48); out.writeLong(p.epoch()); str(out,p.namespace(),64); str(out,p.hash(),64); out.writeByte(p.status()); }
            else if (packet instanceof PackExpectation p) { out.writeByte(49); out.writeLong(p.epoch()); uuid(out,p.id()); }
            else if (packet instanceof NativePackBatch p) {
                out.writeByte(51);
                out.writeLong(p.epoch());
                out.writeByte(p.packs().size());
                for (UUID pack : p.packs()) uuid(out, pack);
            }
            else if (packet instanceof CinematicData p) { out.writeByte(50); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof ActionPickData p) {out.writeByte(46);out.writeShort(p.payload.length);out.write(p.payload);}
            else if (packet instanceof SceneButtonData p) {out.writeByte(45);out.writeShort(p.payload.length);out.write(p.payload);}
            else if (packet instanceof ActorCollisionData p) { out.writeByte(44); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof ClientNoticeData p) { out.writeByte(43); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof FreeTouchData p) { out.writeByte(42); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof SceneMediaData p) { out.writeByte(41); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof AvatarConstraintData p) { out.writeByte(40); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof AvatarContactData p) { out.writeByte(38); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof AvatarData p) { out.writeByte(37); out.writeShort(p.payload.length); out.write(p.payload); }
            else if (packet instanceof CameraData p) { out.writeByte(36); out.writeShort(p.payload.length); out.write(p.payload); }
            if (packet instanceof ResourceBusy p) {
                out.writeByte(35); out.writeLong(p.epoch()); str(out, p.namespace(), 64); str(out, p.hash(), 64);
            }
            if (packet instanceof ResourceReady p) {
                out.writeByte(34); out.writeLong(p.epoch()); str(out, p.namespace(), 64); str(out, p.hash(), 64); out.writeBoolean(p.ready());
            }
            if (packet instanceof VisualCryptoOffer p) {
                out.writeByte(31); out.writeLong(p.epoch()); out.writeByte(p.publicKey.length); out.write(p.publicKey);
            }
            if (packet instanceof VisualCryptoAccept p) {
                out.writeByte(32); out.writeLong(p.epoch()); out.writeByte(p.publicKey.length); out.write(p.publicKey);
            }
            if (packet instanceof VisualEncrypted p) {
                out.writeByte(33); out.writeLong(p.epoch()); out.writeShort(p.bytes.length); out.write(p.bytes);
            }
            if (packet instanceof VisualFeatures p) {
                out.writeByte(10);
                out.writeLong(p.epoch());
                out.writeInt(p.version());
            }
            if (packet instanceof VisualData p) {
                out.writeByte(11);
                out.writeShort(p.payload.length);
                out.write(p.payload);
            }
            if (packet instanceof VisualBatch p) {
                out.writeByte(30); out.writeShort(p.frames.size());
                for (byte[] frame : p.frames) { out.writeShort(frame.length); out.write(frame); }
            }
            if (packet instanceof VisualResync p) {
                out.writeByte(12);
                out.writeLong(p.epoch());
            }
            if (packet instanceof UiFeatures p) {
                out.writeByte(13);
                out.writeLong(p.epoch());
                out.writeInt(p.schema());
            }
            if (packet instanceof UiChunk p) {
                out.writeByte(14);
                out.writeLong(p.epoch());
                uuid(out, p.session());
                out.writeLong(p.revision());
                out.writeByte(p.index());
                out.writeByte(p.total());
                out.writeShort(p.bytes.length);
                out.write(p.bytes);
            }
            if (packet instanceof UiClose p) {
                out.writeByte(15);
                out.writeLong(p.epoch());
                uuid(out, p.session());
            }
            if (packet instanceof UiAction p) {
                out.writeByte(16);
                out.writeLong(p.epoch());
                uuid(out, p.session());
                out.writeLong(p.revision());
                out.writeLong(p.sequence());
                str(out, p.key(), 96);
                str(out, p.value(), 4096);
            }
            if (packet instanceof UiReady p) {
                out.writeByte(17);
                out.writeLong(p.epoch());
                uuid(out, p.session());
                out.writeLong(p.revision());
            }
            if (packet instanceof UiResult p) {
                out.writeByte(18);
                out.writeLong(p.epoch());
                uuid(out, p.session());
                out.writeLong(p.revision());
                out.writeLong(p.sequence());
                out.writeByte(p.outcome().ordinal());
                if (p.draftReply() != null) {
                    out.writeBoolean(p.draftReply().accepted());
                    str(out, p.draftReply().messageId(), 96);
                    str(out, p.draftReply().reason(), 192);
                }
            }
            if (packet instanceof UiInventoryOpen p) {
                out.writeByte(19);
                out.writeLong(p.epoch());
                uuid(out, p.context());
            }
            if (packet instanceof UiInventoryClose p) {
                out.writeByte(20);
                out.writeLong(p.epoch());
                uuid(out, p.context());
            }
            if (packet instanceof AnimationFeatures p) {
                out.writeByte(21);
                out.writeLong(p.epoch());
                out.writeByte(p.schema());
            }
            if (packet instanceof AnimationData p) {
                out.writeByte(22);
                out.writeLong(p.epoch());
                out.writeLong(p.sequence());
                out.write(p.bytes);
            }
            if (packet instanceof AnimationAssetReady p) {
                out.writeByte(23);
                out.writeLong(p.epoch());
                str(out, p.hash(), 64);
                out.writeBoolean(p.ready());
            }
            if (packet instanceof VisualAssetReady p) {
                out.writeByte(25);
                out.writeLong(p.epoch());
                writeVisualReady(out, p);
            }
            if (packet instanceof VisualReadyBatch p) {
                out.writeByte(52);
                out.writeLong(p.epoch());
                out.writeByte(p.entries().size());
                for (var entry : p.entries()) writeVisualReady(out, entry);
            }
            if (packet instanceof AnimationRefresh p) {
                out.writeByte(24);
                out.writeLong(p.epoch());
            }
            if (packet instanceof WorldFeatures p) {
                out.writeByte(26); out.writeLong(p.epoch()); out.writeInt(p.version()); str(out,p.nativeFormat(),64);
            }
            if (packet instanceof WorldData p) {
                out.writeByte(27); out.writeShort(p.payload.length); out.write(p.payload);
            }
            if (packet instanceof AudioBankReady p) {
                out.writeByte(28); out.writeLong(p.epoch()); str(out,p.bank().namespace(),64); str(out,p.bank().hash(),64);
                out.writeBoolean(p.ready()); out.writeShort(p.bank().events().size());
                for (var event : p.bank().events()) str(out,event,225);
            }
            if (packet instanceof AudioBankRequest p) { out.writeByte(29); out.writeLong(p.epoch()); }
            out.flush();
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Oversized frame");
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] readBounded(DataInputStream in, int n, int max) throws IOException {
        if (n > max || n > in.available()) throw new IllegalArgumentException("Invalid byte length");
        return in.readNBytes(n);
    }

    public static Packet decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Oversized frame");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            Packet p =
                    switch (in.readUnsignedByte()) {
                        case 39 -> new ActorControlData(readBounded(in, in.readUnsignedShort(), ActorControlWire.MAX_PACKET));
                        case 47 -> new PhysicsData(readBounded(in, in.readUnsignedShort(), PhysicsWire.MAX_BYTES));
                        case 48 -> new ResourceCatalog(in.readLong(), str(in,64), str(in,64), in.readUnsignedByte());
                        case 49 -> new PackExpectation(in.readLong(), uuid(in));
                        case 51 -> {
                            long epoch = in.readLong();
                            int count = in.readUnsignedByte();
                            if (count < 1 || count > NativePackBatch.MAX_PACKS || count * 16 > in.available())
                                throw new IllegalArgumentException("Invalid vanilla pack batch size");
                            var packs = new ArrayList<UUID>(count);
                            for (int i = 0; i < count; i++) packs.add(uuid(in));
                            yield new NativePackBatch(epoch, packs);
                        }
                        case 50 -> new CinematicData(readBounded(in, in.readUnsignedShort(), CinematicWire.MAX_BYTES));
                        case 46 -> new ActionPickData(readBounded(in,in.readUnsignedShort(),ActionPickWire.MAX_PACKET));
                        case 45 -> new SceneButtonData(readBounded(in,in.readUnsignedShort(),SceneButtonWire.MAX_PACKET));
                        case 44 -> new ActorCollisionData(readBounded(in, in.readUnsignedShort(), ActorCollisionWire.MAX_PACKET));
                        case 43 -> new ClientNoticeData(readBounded(in, in.readUnsignedShort(), ClientNoticeWire.MAX_PACKET));
                        case 42 -> new FreeTouchData(readBounded(in,in.readUnsignedShort(),FreeTouchWire.MAX_PACKET));
                        case 41 -> new SceneMediaData(readBounded(in, in.readUnsignedShort(), SceneMediaWire.MAX_PACKET));
                        case 40 -> new AvatarConstraintData(readBounded(in, in.readUnsignedShort(), AvatarConstraintWire.MAX_PACKET));
                        case 38 -> new AvatarContactData(readBounded(in, in.readUnsignedShort(), AvatarContactWire.MAX_PACKET));
                        case 37 -> new AvatarData(readBounded(in, in.readUnsignedShort(), AvatarWire.MAX_PACKET));
                        case 36 -> new CameraData(readBounded(in, in.readUnsignedShort(), 384));
                        case 35 -> new ResourceBusy(in.readLong(), str(in,64), str(in,64));
                        case 34 -> new ResourceReady(in.readLong(), str(in,64), str(in,64), bool(in));
                        case 31 -> new VisualCryptoOffer(in.readLong(), readBounded(in, in.readUnsignedByte(), 128));
                        case 32 -> new VisualCryptoAccept(in.readLong(), readBounded(in, in.readUnsignedByte(), 128));
                        case 33 -> new VisualEncrypted(in.readLong(), readBounded(in, in.readUnsignedShort(), MAX_BYTES - 11));
                        case 30 -> {
                            int count = in.readUnsignedShort();
                            if (count < 1 || count > 128) throw new IllegalArgumentException("Visual batch count");
                            var frames = new ArrayList<byte[]>(count);
                            for (int i = 0; i < count; i++) {
                                int length = in.readUnsignedShort();
                                if (length < 1 || length > in.available()) throw new IllegalArgumentException("Visual batch frame length");
                                frames.add(in.readNBytes(length));
                            }
                            yield new VisualBatch(frames);
                        }
                        case 28 -> audioBank(in);
                        case 29 -> new AudioBankRequest(in.readLong());
                        case 26 -> new WorldFeatures(in.readLong(),in.readInt(),str(in,64));
                        case 27 -> {
                            int size=in.readUnsignedShort();
                            if(size>MAX_BYTES-8 || size>in.available())throw new IllegalArgumentException("World payload limit");
                            yield new WorldData(in.readNBytes(size));
                        }
                        case 25 -> readVisualReady(in, in.readLong());
                        case 52 -> {
                            long epoch = in.readLong();
                            int count = in.readUnsignedByte();
                            if (count < 1 || count > VisualReadyBatch.MAX_ENTRIES)
                                throw new IllegalArgumentException("Visual readiness batch size");
                            var entries = new ArrayList<VisualAssetReady>(count);
                            for (int i = 0; i < count; i++) entries.add(readVisualReady(in, epoch));
                            yield new VisualReadyBatch(epoch, entries);
                        }
                        case 21 -> new AnimationFeatures(in.readLong(), in.readUnsignedByte());
                        case 24 -> new AnimationRefresh(in.readLong());
                        case 23 -> new AnimationAssetReady(in.readLong(), str(in, 64), bool(in));
                        case 22 ->
                                new AnimationData(in.readLong(), in.readLong(), in.readAllBytes());
                        case 19 -> new UiInventoryOpen(in.readLong(), uuid(in));
                        case 20 -> new UiInventoryClose(in.readLong(), uuid(in));
                        case 17 -> new UiReady(in.readLong(), uuid(in), in.readLong());
                        case 18 -> {
                            long e = in.readLong();
                            UUID id = uuid(in);
                            long r = in.readLong(), s = in.readLong();
                            int o = in.readUnsignedByte();
                            if (o >= Uis.Outcome.values().length)
                                throw new IllegalArgumentException("UI outcome");
                            Uis.DraftReply draft = in.available() == 0 ? null
                                    : new Uis.DraftReply(bool(in), str(in, 96), str(in, 192));
                            yield new UiResult(e, id, r, s, Uis.Outcome.values()[o], draft);
                        }
                        case 13 -> new UiFeatures(in.readLong(), in.readInt());
                        case 14 -> {
                            long e = in.readLong();
                            UUID id = uuid(in);
                            long r = in.readLong();
                            int i = in.readUnsignedByte(),
                                    t = in.readUnsignedByte(),
                                    n = in.readUnsignedShort();
                            if (n > 24576) throw new IllegalArgumentException("UI chunk length");
                            byte[] b = in.readNBytes(n);
                            if (b.length != n) throw new EOFException();
                            yield new UiChunk(e, id, r, i, t, b);
                        }
                        case 15 -> new UiClose(in.readLong(), uuid(in));
                        case 16 ->
                                new UiAction(
                                        in.readLong(),
                                        uuid(in),
                                        in.readLong(),
                                        in.readLong(),
                                        str(in, 96),
                                        str(in, 4096));
                        case 10 -> new VisualFeatures(in.readLong(), in.readInt());
                        case 11 -> {
                            int n = in.readUnsignedShort();
                            if (n > MAX_BYTES - 8)
                                throw new IllegalArgumentException("Visual payload limit");
                            byte[] b = in.readNBytes(n);
                            if (b.length != n) throw new EOFException();
                            yield new VisualData(b);
                        }
                        case 12 -> new VisualResync(in.readLong());
                        case 0 -> new Hello(in.readInt(), str(in, 64));
                        case 1 -> new Welcome(in.readLong(), str(in, 128), str(in, 128));
                        case 2 -> new Consent(in.readLong(), bool(in));
                        case 3 -> {
                            long e = in.readLong(), r = in.readLong();
                            boolean snap = bool(in);
                            int n = count(in);
                            var list = new ArrayList<ActionDefinition>();
                            for (int i = 0; i < n; i++) list.add(action(in));
                            n = count(in);
                            var remove = new ArrayList<ActionId>();
                            for (int i = 0; i < n; i++) remove.add(new ActionId(str(in, 128)));
                            if (list.stream().map(ActionDefinition::id).distinct().count()
                                            != list.size()
                                    || new HashSet<>(remove).size() != remove.size()
                                    || list.stream().anyMatch(a -> remove.contains(a.id())))
                                throw new IllegalArgumentException("Duplicate manifest ID");
                            yield new Manifest(e, r, snap, list, remove);
                        }
                        case 4 -> new Ack(in.readLong(), in.readLong());
                        case 5 ->
                                new Input(
                                        in.readLong(),
                                        in.readLong(),
                                        new ActionId(str(in, 128)),
                                        event(in.readUnsignedByte()));
                        case 6 -> new Reset(in.readLong());
                        case 8 -> new Probe();
                        case 9 -> {
                            long e = in.readLong();
                            int n = count(in);
                            if (n > 16) throw new IllegalArgumentException("Too many contexts");
                            var cs = new ArrayList<InputContext>();
                            for (int i = 0; i < n; i++) {
                                var id = new ActionId(str(in, 128));
                                var modes = ids(in);
                                var commands = ids(in);
                                var mode = new ActionId(str(in, 128));
                                var up = new ActionId(str(in, 128));
                                var down = new ActionId(str(in, 128));
                                var chat = new ActionId(str(in, 128));
                                int m = count(in);
                                var shift = new HashMap<ActionId, ActionId>();
                                for (int j = 0; j < m; j++)
                                    if (shift.put(
                                                    new ActionId(str(in, 128)),
                                                    new ActionId(str(in, 128)))
                                            != null)
                                        throw new IllegalArgumentException("Duplicate modifier");
                                cs.add(
                                        new InputContext(
                                                id, modes, commands, mode, up, down, chat, shift));
                            }
                            yield new Contexts(e, cs);
                        }
                        case 7 -> {
                            long e = in.readLong();
                            int n = count(in);
                            var ids = new ArrayList<ActionId>();
                            for (int i = 0; i < n; i++) ids.add(new ActionId(str(in, 128)));
                            if (new HashSet<>(ids).size() != ids.size())
                                throw new IllegalArgumentException("Duplicate hold");
                            yield new Held(e, ids);
                        }
                        default -> throw new IllegalArgumentException("Unknown frame");
                    };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing frame bytes");
            return p;
        } catch (IOException | IndexOutOfBoundsException e) {
            throw new IllegalArgumentException("Malformed frame", e);
        }
    }

    private static void writeVisualReady(DataOutputStream out, VisualAssetReady ready) throws IOException {
        str(out, ready.asset().value(), 128);
        str(out, ready.hash(), 64);
        out.writeLong(ready.request());
        out.writeBoolean(ready.ready());
    }

    private static VisualAssetReady readVisualReady(DataInputStream in, long epoch) throws IOException {
        return new VisualAssetReady(epoch, new ActionId(str(in, 128)), str(in, 64), in.readLong(), bool(in));
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static boolean bool(DataInputStream in) throws IOException {
        int b = in.readUnsignedByte();
        if (b > 1) throw new IllegalArgumentException("Invalid boolean");
        return b == 1;
    }

    private static void ids(DataOutputStream out, Set<ActionId> ids) throws IOException {
        count(out, ids.size());
        for (var id : new TreeSet<>(ids)) str(out, id.value(), 128);
    }

    private static Set<ActionId> ids(DataInputStream in) throws IOException {
        int n = count(in);
        var ids = new HashSet<ActionId>();
        for (int i = 0; i < n; i++)
            if (!ids.add(new ActionId(str(in, 128))))
                throw new IllegalArgumentException("Duplicate action");
        return ids;
    }

    private static EventType event(int ordinal) {
        if (ordinal >= EventType.values().length)
            throw new IllegalArgumentException("Unknown event");
        return EventType.values()[ordinal];
    }

    private static void action(DataOutputStream out, ActionDefinition a) throws IOException {
        str(out, a.id().value(), 128);
        str(out, a.category(), 96);
        str(out, a.name(), 160);
        str(out, a.description(), 512);
        int bits = 0;
        for (var t : a.events()) bits |= 1 << t.ordinal();
        out.writeByte(bits);
        out.writeByte(a.recommendedKeys().size());
        for (int k : a.recommendedKeys()) out.writeInt(k);
        out.writeByte(a.scope().ordinal());
        out.writeByte(a.translations().size());
        for (var e : new TreeMap<>(a.translations()).entrySet()) {
            str(out, e.getKey(), 16);
            str(out, e.getValue().category(), 96);
            str(out, e.getValue().name(), 160);
            str(out, e.getValue().description(), 512);
        }
    }

    private static ActionDefinition action(DataInputStream in) throws IOException {
        var id = new ActionId(str(in, 128));
        var cat = str(in, 96);
        var name = str(in, 160);
        var desc = str(in, 512);
        int bits = in.readUnsignedByte();
        if (bits == 0 || (bits & ~63) != 0)
            throw new IllegalArgumentException("Unknown capability");
        var events = EnumSet.noneOf(EventType.class);
        for (var t : EventType.values()) if ((bits & (1 << t.ordinal())) != 0) events.add(t);
        int n = in.readUnsignedByte();
        if (n > 4) throw new IllegalArgumentException("Too many keys");
        var keys = new ArrayList<Integer>();
        for (int i = 0; i < n; i++) keys.add(in.readInt());
        int scope = in.readUnsignedByte();
        if (scope > 1) throw new IllegalArgumentException("Unknown scope");
        int languages = in.readUnsignedByte();
        if (languages > 2) throw new IllegalArgumentException("Too many languages");
        var texts = new HashMap<String, ActionDefinition.Text>();
        for (int i = 0; i < languages; i++) {
            String language = str(in, 16);
            var text = new ActionDefinition.Text(str(in, 96), str(in, 160), str(in, 512));
            if (texts.put(language, text) != null)
                throw new IllegalArgumentException("Duplicate action locale");
        }
        return new ActionDefinition(
                id, cat, name, desc, events, keys, Scope.values()[scope], texts);
    }

    private static AudioBankReady audioBank(DataInputStream in) throws IOException {
        long epoch=in.readLong(); String namespace=str(in,64), hash=str(in,64); boolean ready=in.readBoolean();
        int count=in.readUnsignedShort(); if(count<1 || count>256) throw new IllegalArgumentException("Audio event limit");
        var events=new ArrayList<String>(count); for(int i=0;i<count;i++) events.add(str(in,225));
        return new AudioBankReady(epoch,new Visuals.AudioBank(namespace,hash,events),ready);
    }

    private static int count(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        if (n > MAX_ACTIONS) throw new IllegalArgumentException("Too many actions");
        return n;
    }

    private static void count(DataOutputStream out, int n) throws IOException {
        if (n > MAX_ACTIONS) throw new IllegalArgumentException("Too many actions");
        out.writeShort(n);
    }

    private static void str(DataOutputStream out, String s, int max) throws IOException {
        if (s.length() > max) throw new IllegalArgumentException("String too long");
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.writeShort(b.length);
        out.write(b);
    }

    private static String str(DataInputStream in, int max) throws IOException {
        int n = in.readUnsignedShort();
        if (n > max * 4) throw new IllegalArgumentException("String too long");
        byte[] b = in.readNBytes(n);
        if (b.length != n) throw new EOFException();
        String s = new String(b, StandardCharsets.UTF_8);
        if (s.length() > max || !Arrays.equals(b, s.getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("Invalid UTF-8");
        return s;
    }
}
