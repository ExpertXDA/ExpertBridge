package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.*;
import java.security.*;
import java.util.*;

/** Versioned personal storage payload for one native playerdata participant. No standalone disk commit is implied. */
public final class PlayerSlotData {
    public static final int FORMAT = 1, MAX_BYTES = 8 * 1024 * 1024, MAX_ITEM = 1024 * 1024;

    public enum Phase {
        SETTLED,
        OPEN,
        QUARANTINED
    }

    public record Group(
            String title,
            ItemStores.DeathPolicy death,
            ItemStores.ClosePolicy close,
            Map<String, byte[]> items) {
        public Group {
            Objects.requireNonNull(title);
            Objects.requireNonNull(death);
            Objects.requireNonNull(close);
            if (title.length() > 160 || items.size() > 4096)
                throw new IllegalArgumentException("Storage group limit");
            var copy = new LinkedHashMap<String, byte[]>();
            long size = 0;
            for (var e : items.entrySet()) {
                if (!e.getKey().matches("[a-zA-Z0-9_.-]{1,96}")
                        || e.getValue().length > MAX_ITEM
                        || (size += e.getValue().length) > MAX_BYTES)
                    throw new IllegalArgumentException("Stored item limit");
                copy.put(e.getKey(), e.getValue().clone());
            }
            items = Collections.unmodifiableMap(copy);
        }

        @Override
        public Map<String, byte[]> items() {
            var copy = new LinkedHashMap<String, byte[]>();
            items.forEach((k, v) -> copy.put(k, v.clone()));
            return copy;
        }
    }

    public record State(
            UUID player,
            String server,
            Phase phase,
            long revision,
            Map<ActionId, Group> groups,
            List<byte[]> recovery,
            byte[] before) {
        public State {
            Objects.requireNonNull(player);
            Wire.identity(server);
            Objects.requireNonNull(phase);
            Objects.requireNonNull(before);
            if (revision < 0
                    || groups.size() > 128
                    || recovery.size() > 4096
                    || before.length > MAX_BYTES)
                throw new IllegalArgumentException("Personal storage limit");
            long size = before.length;
            for (var g : groups.values()) for (var b : g.items.values()) size += b.length;
            for (var b : recovery) {
                if (b.length > MAX_ITEM) throw new IllegalArgumentException("Recovery item limit");
                size += b.length;
            }
            if (size > MAX_BYTES) throw new IllegalArgumentException("Personal storage byte limit");
            groups = Collections.unmodifiableMap(new LinkedHashMap<>(groups));
            var copied = new ArrayList<byte[]>();
            for (var item : recovery) copied.add(item.clone());
            recovery = Collections.unmodifiableList(copied);
            before = before.clone();
        }

        @Override
        public List<byte[]> recovery() {
            return recovery.stream().map(byte[]::clone).toList();
        }

        @Override
        public byte[] before() {
            return before.clone();
        }
    }

    private PlayerSlotData() {}

    public static State empty(UUID player, String server) {
        return new State(player, server, Phase.SETTLED, 0, Map.of(), List.of(), new byte[0]);
    }

    public static byte[] encode(State state) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(0x45425053);
            out.writeInt(FORMAT);
            out.writeLong(state.player.getMostSignificantBits());
            out.writeLong(state.player.getLeastSignificantBits());
            out.writeUTF(state.server);
            out.writeByte(state.phase.ordinal());
            out.writeLong(state.revision);
            out.writeInt(state.groups.size());
            for (var e : state.groups.entrySet()) {
                out.writeUTF(e.getKey().value());
                var g = e.getValue();
                out.writeUTF(g.title);
                out.writeByte(g.death.ordinal());
                out.writeByte(g.close.ordinal());
                out.writeInt(g.items.size());
                for (var item : g.items.entrySet()) {
                    out.writeUTF(item.getKey());
                    blob(out, item.getValue());
                }
                if (bytes.size() > MAX_BYTES)
                    throw new IllegalArgumentException("Personal storage byte limit");
            }
            out.writeInt(state.recovery.size());
            for (var item : state.recovery) blob(out, item);
            blob(out, state.before);
            out.flush();
            bytes.write(digest(bytes.toByteArray()));
            if (bytes.size() > MAX_BYTES)
                throw new IllegalArgumentException("Personal storage byte limit");
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static State decode(byte[] bytes, UUID player, String server) throws IOException {
        if (bytes.length < 64 || bytes.length > MAX_BYTES)
            throw new IOException("Personal storage size invalid; original must be preserved");
        int length = bytes.length - 32;
        if (!MessageDigest.isEqual(
                digest(Arrays.copyOf(bytes, length)),
                Arrays.copyOfRange(bytes, length, bytes.length)))
            throw new IOException("Personal storage checksum mismatch");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes, 0, length))) {
            if (in.readInt() != 0x45425053 || in.readInt() != FORMAT)
                throw new IOException("Unsupported personal storage version");
            UUID owner = new UUID(in.readLong(), in.readLong());
            String origin = in.readUTF();
            if (!owner.equals(player) || !origin.equals(server))
                throw new IOException("Personal storage identity mismatch");
            int phase = in.readUnsignedByte();
            if (phase >= Phase.values().length)
                throw new IOException("Unknown personal storage phase");
            long revision = in.readLong();
            int n = count(in, 128);
            var groups = new LinkedHashMap<ActionId, Group>();
            for (int i = 0; i < n; i++) {
                var id = new ActionId(in.readUTF());
                String title = in.readUTF();
                int death = in.readUnsignedByte(), close = in.readUnsignedByte();
                if (death >= ItemStores.DeathPolicy.values().length
                        || close >= ItemStores.ClosePolicy.values().length)
                    throw new IOException("Unknown item policy");
                int slots = count(in, 4096);
                var items = new LinkedHashMap<String, byte[]>();
                for (int j = 0; j < slots; j++)
                    if (items.put(in.readUTF(), blob(in, MAX_ITEM)) != null)
                        throw new IOException("Duplicate stored slot");
                if (groups.put(
                                id,
                                new Group(
                                        title,
                                        ItemStores.DeathPolicy.values()[death],
                                        ItemStores.ClosePolicy.values()[close],
                                        items))
                        != null) throw new IOException("Duplicate stored group");
            }
            int recovered = count(in, 4096);
            var recovery = new ArrayList<byte[]>();
            for (int i = 0; i < recovered; i++) recovery.add(blob(in, MAX_ITEM));
            byte[] before = blob(in, MAX_BYTES);
            if (in.available() != 0) throw new IOException("Trailing personal storage data");
            return new State(
                    player, server, Phase.values()[phase], revision, groups, recovery, before);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid personal storage; original must be preserved", e);
        }
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max) throw new IOException("Personal storage count limit");
        return n;
    }

    private static void blob(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static byte[] blob(DataInputStream in, int max) throws IOException {
        int n = count(in, max);
        byte[] bytes = in.readNBytes(n);
        if (bytes.length != n) throw new EOFException();
        return bytes;
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
