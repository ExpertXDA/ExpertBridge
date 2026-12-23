package dev.expertbridge.core;

import dev.expertbridge.api.WorldVisuals;
import java.io.ByteArrayOutputStream;
import java.util.*;

/** Per-connection, all-or-nothing reassembly. Incomplete frames never reach the renderer. */
public final class WorldAssembly {
    public record Completed(long ticket, WorldWire.Kind kind, Object value, String hash, byte[] programBytes) {
        public Completed(long ticket, WorldWire.Kind kind, Object value, String hash) {
            this(ticket, kind, value, hash, null);
        }
        @Override public byte[] programBytes() { return programBytes == null ? null : programBytes.clone(); }
    }
    private static final class Pending {
        final WorldWire.Fragment header;
        final byte[][] pieces;
        final long expires;
        int received;
        Pending(WorldWire.Fragment header, long now) {
            this.header = header; pieces = new byte[header.count()][]; expires = now + 2000;
        }
    }
    private final Map<Long, Pending> pending = new LinkedHashMap<>();
    public void clear() { pending.clear(); }
    public void expire(long now) { pending.values().removeIf(value -> value.expires < now); }
    public List<WorldWire.Fragment> expired(long now) {
        var expired=new ArrayList<WorldWire.Fragment>();
        for(var entry:List.copyOf(pending.entrySet()))if(entry.getValue().expires<=now) {
            expired.add(entry.getValue().header);pending.remove(entry.getKey());
        }
        return expired;
    }
    public int pending() { return pending.size(); }
    public Completed accept(WorldWire.Fragment fragment, long now) {
        expire(now);
        Pending entry = pending.get(fragment.ticket());
        if (entry == null) {
            if (pending.size() >= 8) throw new IllegalArgumentException("World assembly residency limit");
            entry = new Pending(fragment, now); pending.put(fragment.ticket(),entry);
        }
        var header = entry.header;
        if (header.kind() != fragment.kind() || header.count() != fragment.count()
                || header.totalBytes() != fragment.totalBytes() || !header.hash().equals(fragment.hash())) {
            pending.remove(fragment.ticket()); throw new IllegalArgumentException("Conflicting world fragment");
        }
        byte[] previous = entry.pieces[fragment.index()];
        if (previous != null) {
            if (!Arrays.equals(previous, fragment.bytes())) throw new IllegalArgumentException("Conflicting duplicate world fragment");
            return null;
        }
        entry.pieces[fragment.index()] = fragment.bytes(); entry.received++;
        if (entry.received < header.count()) return null;
        pending.remove(fragment.ticket());
        var bytes = new ByteArrayOutputStream(header.totalBytes());
        for (byte[] piece : entry.pieces) bytes.writeBytes(piece);
        byte[] value = bytes.toByteArray();
        if (value.length != header.totalBytes() || value.length > WorldVisuals.MAX_FRAME_BYTES
                || !WorldCodec.hash(value).equals(header.hash())) throw new IllegalArgumentException("World frame hash");
        Object decoded = header.kind() == WorldWire.Kind.FRAME && BlockFrameCodec.encoded(value)
                ? BlockFrameCodec.decode(value) : WorldCodec.decode(value);
        return new Completed(fragment.ticket(), header.kind(), decoded, header.hash(),
                header.kind() == WorldWire.Kind.PROGRAM ? value : null);
    }
}
