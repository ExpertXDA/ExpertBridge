package dev.expertbridge.client;

import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.core.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/** Disk work stays off the render thread; only authenticated, decoded assets are advertised. */
final class MeshCacheClient {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r, "ExpertBridge resource cache"); thread.setDaemon(true); return thread;
    });
    private static final Map<String, VisualMesh.Asset> meshes = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> bytes = new ConcurrentHashMap<>();
    private static final CompletableFuture<EncryptedMeshCache> READY = CompletableFuture.supplyAsync(() -> {
        try {
            var base = Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge");
            var cache = new EncryptedMeshCache(base.resolve("resource-cache"), base.resolve("cache-key.bin"));
            for (String hash : cache.hashes()) {
                var entry = cache.getBytes(hash);
                if (entry.isEmpty()) continue;
                bytes.put(hash, entry.get());
                try { meshes.put(hash, VisualMeshCodec.decode(entry.get())); } catch (IllegalArgumentException ignored) { }
            }
            return cache;
        } catch (Exception failure) { return null; }
    }, IO);
    private MeshCacheClient() {}
    static void inventory(Consumer<List<String>> callback) {
        READY.thenAccept(cache -> Minecraft.getInstance().execute(() -> callback.accept(bytes.keySet().stream().sorted(Comparator.<String>comparingInt(h -> isArchive(bytes.get(h)) ? 0 : 1).thenComparing(h -> h)).limit(900).toList())));
    }
    private static boolean isArchive(byte[] data) {
        return data != null && data.length >= 4 && data[0] == 'P' && data[1] == 'K'
                && data[2] == 3 && data[3] == 4;
    }
    static Optional<VisualMesh.Asset> get(String hash) { return Optional.ofNullable(meshes.get(hash)); }
    static Optional<byte[]> getBytes(String hash) { return Optional.ofNullable(bytes.get(hash)).map(byte[]::clone); }
    static void put(VisualMesh.Asset mesh) {
        byte[] data = VisualMeshCodec.encode(mesh); String hash = VisualMeshAssembly.sha256(data);
        meshes.put(hash, mesh); bytes.put(hash, data);
        READY.thenAcceptAsync(cache -> { if (cache != null) try { cache.putBytes(data); } catch (Exception ignored) { } }, IO);
    }
    static void putBytes(byte[] data) {
        byte[] copy = data.clone(); bytes.put(VisualMeshAssembly.sha256(copy), copy);
        READY.thenAcceptAsync(cache -> { if (cache != null) try { cache.putBytes(copy); } catch (Exception ignored) { } }, IO);
    }
    static void clearInventory() { meshes.clear(); bytes.clear(); }
}
