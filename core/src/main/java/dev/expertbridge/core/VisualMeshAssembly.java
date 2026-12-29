package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.security.*;
import java.util.*;

/** Session-owned bounded chunk assembly. Call only after authentication/epoch/sequence validation. */
public final class VisualMeshAssembly {
    public static final int MAX_RESIDENT_BYTES = 16 * 1024 * 1024, MAX_ASSETS = 256;
    public static int assetLimit(int version) { return version >= 10 ? MAX_ASSETS : 64; }
    public static int byteLimit(int version) { return version >= 10 ? MAX_RESIDENT_BYTES : 4 * 1024 * 1024; }
    private static final long IDLE_TTL_MILLIS = 10_000, MAX_DURATION_MILLIS = 120_000;

    private static final class Pending {
        final String sha;
        final byte[] bytes;
        final int count;
        final long started;
        long lastActivity;
        int next;

        Pending(VisualWire.MeshChunk c, long now) {
            sha = c.sha256();
            bytes = new byte[c.totalBytes()];
            count = c.count();
            started = now;
            lastActivity = now;
        }
    }

    private final Map<ActionId, Pending> pending = new HashMap<>();
    private int bytes;

    public void clear() {
        pending.clear();
        bytes = 0;
    }

    public int pendingBytes() {
        return bytes;
    }

    public void forget(ActionId id) {
        var old = pending.remove(id);
        if (old != null) bytes -= old.bytes.length;
    }

    public void expire(long now) {
        var it = pending.values().iterator();
        while (it.hasNext()) {
            var p = it.next();
            if (now < p.lastActivity || now - p.lastActivity > IDLE_TTL_MILLIS
                    || now - p.started > MAX_DURATION_MILLIS) {
                bytes -= p.bytes.length;
                it.remove();
            }
        }
    }

    public VisualMesh.Asset accept(VisualWire.MeshChunk c, long now) {
        expire(now);
        var p = pending.get(c.id());
        if (p == null) {
            if (c.index() != 0
                    || pending.size() >= 16
                    || bytes + c.totalBytes() > MAX_RESIDENT_BYTES)
                throw new IllegalArgumentException("Mesh assembly budget/order");
            p = new Pending(c, now);
            pending.put(c.id(), p);
            bytes += p.bytes.length;
        }
        if (!p.sha.equals(c.sha256())
                || p.bytes.length != c.totalBytes()
                || p.count != c.count()
                || p.next != c.index()) {
            clear();
            throw new IllegalArgumentException("Conflicting mesh stream");
        }
        p.lastActivity = now;
        var chunk = c.bytes();
        System.arraycopy(
                chunk, 0, p.bytes, c.index() * VisualWire.MeshChunk.CHUNK_BYTES, chunk.length);
        p.next++;
        if (p.next < p.count) return null;
        pending.remove(c.id());
        bytes -= p.bytes.length;
        if (!sha256(p.bytes).equals(p.sha))
            throw new IllegalArgumentException("Mesh digest mismatch");
        var asset = VisualMeshCodec.decode(p.bytes);
        if (!asset.id().equals(c.id()))
            throw new IllegalArgumentException("Mesh identity mismatch");
        return asset;
    }

    /** Content-addressed proxy identity. The validated definition includes its original ID. */
    public static ActionId scopedMesh(VisualMesh.Asset mesh) {
        return scopedMesh(mesh, sha256(VisualMeshCodec.encode(mesh)));
    }

    /** Reuse the digest of a verified, canonical encoded mesh. */
    public static ActionId scopedMesh(VisualMesh.Asset mesh, String hash) {
        String namespace = mesh.id().value().split(":", 2)[0];
        return new ActionId(namespace + ":m/" + hash.substring(0, 44));
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    public static List<VisualWire.MeshChunk> chunks(VisualMesh.Asset asset) {
        byte[] bytes = VisualMeshCodec.encode(asset);
        String sha = sha256(bytes);
        int count =
                (bytes.length + VisualWire.MeshChunk.CHUNK_BYTES - 1)
                        / VisualWire.MeshChunk.CHUNK_BYTES;
        var result = new ArrayList<VisualWire.MeshChunk>();
        for (int index = 0; index < count; index++)
            result.add(
                    new VisualWire.MeshChunk(
                            asset.id(),
                            sha,
                            index,
                            count,
                            bytes.length,
                            Arrays.copyOfRange(
                                    bytes,
                                    index * VisualWire.MeshChunk.CHUNK_BYTES,
                                    Math.min(
                                            bytes.length,
                                            (index + 1) * VisualWire.MeshChunk.CHUNK_BYTES))));
        return List.copyOf(result);
    }
}
