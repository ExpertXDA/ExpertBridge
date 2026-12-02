package dev.expertbridge.client;

import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.core.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/** Disk work stays off the render thread; only authenticated, decoded assets are advertised. */
final class MeshCacheClient {
    private static final int MAX_ENTRIES = 1024;
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final long MAX_PENDING_DISK_BYTES = 16L * 1024 * 1024;
    private static final AtomicLong pendingDiskBytes = new AtomicLong();
    private record Entry(byte[] data, VisualMesh.Asset mesh) {}
    private static final Map<String, Entry> entries = new LinkedHashMap<>(64, .75f, true);
    private static long residentBytes;
    private static final ExecutorService IO = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(256), r -> {
        var thread = new Thread(r, "ExpertBridge resource cache"); thread.setDaemon(true); return thread;
    });
    private static final CompletableFuture<EncryptedMeshCache> READY = CompletableFuture.supplyAsync(() -> {
        try {
            var base = Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge");
            var cache = new EncryptedMeshCache(base.resolve("resource-cache"), base.resolve("cache-key.bin"));
            for (String hash : cache.hashes()) {
                var entry = cache.getBytes(hash);
                if (entry.isEmpty()) continue;
                byte[] data = entry.get();
                VisualMesh.Asset mesh = null;
                if (!isArchive(data)) {
                    try { mesh = VisualMeshCodec.decode(data); }
                    catch (IllegalArgumentException invalid) { continue; }
                }
                remember(hash, data, mesh);
            }
            return cache;
        } catch (Exception failure) { return null; }
    }, IO);
    private MeshCacheClient() {}
    static void inventory(Consumer<List<String>> callback) {
        READY.thenAccept(cache -> Minecraft.getInstance().execute(() -> callback.accept(hashes())));
    }
    private static boolean isArchive(byte[] data) {
        return data != null && data.length >= 4 && data[0] == 'P' && data[1] == 'K'
                && data[2] == 3 && data[3] == 4;
    }
    static Optional<VisualMesh.Asset> get(String hash) { return lookup(hash).map(Entry::mesh); }
    static Optional<byte[]> getBytes(String hash) { return lookup(hash).map(entry -> entry.data().clone()); }
    static void put(VisualMesh.Asset mesh) {
        byte[] data = VisualMeshCodec.encode(mesh); String hash = VisualMeshAssembly.sha256(data);
        remember(hash, data, mesh);
        persist(data);
    }
    static void putBytes(byte[] data) {
        byte[] copy = data.clone();
        remember(VisualMeshAssembly.sha256(copy), copy, null);
        persist(copy);
    }
    private static void persist(byte[] data) {
        READY.thenAccept(cache -> {
            if (cache == null) return;
            if (pendingDiskBytes.addAndGet(data.length) > MAX_PENDING_DISK_BYTES) {
                pendingDiskBytes.addAndGet(-data.length);
                return;
            }
            try {
                IO.execute(() -> {
                    try { cache.putBytes(data); } catch (Exception ignored) { }
                    finally { pendingDiskBytes.addAndGet(-data.length); }
                });
            } catch (RejectedExecutionException busy) {
                // Disk persistence is opportunistic. The bounded session cache still owns the data.
                pendingDiskBytes.addAndGet(-data.length);
            }
        });
    }
    private static synchronized Optional<Entry> lookup(String hash) {
        return Optional.ofNullable(entries.get(hash));
    }
    private static synchronized List<String> hashes() {
        return entries.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Entry>>comparingInt(entry -> isArchive(entry.getValue().data()) ? 0 : 1)
                        .thenComparing(Map.Entry::getKey))
                .limit(900).map(Map.Entry::getKey).toList();
    }
    private static synchronized void remember(String hash, byte[] data, VisualMesh.Asset mesh) {
        Entry previous = entries.put(hash, new Entry(data, mesh));
        residentBytes += data.length - (previous == null ? 0 : previous.data().length);
        while (residentBytes > MAX_BYTES || entries.size() > MAX_ENTRIES) {
            var oldest = entries.entrySet().iterator();
            residentBytes -= oldest.next().getValue().data().length;
            oldest.remove();
        }
    }
    static synchronized void clearInventory() {
        entries.clear();
        residentBytes = 0;
    }
}
