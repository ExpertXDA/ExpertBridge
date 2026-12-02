package dev.expertbridge.client;

import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.core.AvatarAssetCache;
import dev.expertbridge.core.EncryptedMeshCache;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.VisualMeshCodec;
import java.io.IOException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

final class MeshCacheClient {
    private static final int MAX_PENDING_DISK_BYTES = 16 * 1024 * 1024;
    private static final AtomicLong pendingBytes = new AtomicLong();
    private record Entry(byte[] data, VisualMesh.Asset mesh) {}
    static final class BytesHandle {
        private final byte[] data;

        private BytesHandle(byte[] data) { this.data = data; }
        int size() { return data.length; }
        byte[] copyForWorker() { return data.clone(); }
    }
    private static final AvatarAssetCache<Entry> resident = new AvatarAssetCache<>(900, 48 * 1024 * 1024);
    private static final Set<String> residentBundles = new HashSet<>();
    private static final ExecutorService io = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(124), task -> {
                var thread = new Thread(task, "ExpertBridge resource cache");
                thread.setDaemon(true);
                return thread;
            });
    private static final CompletableFuture<EncryptedMeshCache> disk = CompletableFuture.supplyAsync(() -> {
        var root = Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge");
        try {
            return new EncryptedMeshCache(root.resolve("resource-cache"), root.resolve("cache-key.bin"));
        } catch (IOException failure) {
            return null;
        }
    }, io);
    private static String scope = "";
    private static long generation;
    private static boolean warmed;

    private MeshCacheClient() {}

    static void inventory(String origin, Consumer<List<String>> callback) {
        long session = open(origin);
        if (origin.isEmpty()) {
            callback.accept(List.of());
            return;
        }
        disk.thenAccept(cache -> submit(() -> {
            if (cache != null && needsWarm(session)) {
                try {
                    for (String hash : cache.hashes(origin)) {
                        if (!needsWarm(session)) break;
                        var data = cache.getBytes(hash);
                        if (data.isPresent()) {
                            byte[] bytes = data.get();
                            if (archive(bytes)) retain(session, hash, new Entry(bytes, null));
                            else {
                                try {
                                    retain(session, hash, new Entry(bytes, VisualMeshCodec.decode(bytes)));
                                } catch (IllegalArgumentException invalid) {
                                    // An invalid cache entry is never advertised.
                                }
                            }
                        }
                    }
                } catch (IOException failure) {
                    // This session can download on demand when the local cache is unavailable.
                }
                synchronized (MeshCacheClient.class) {
                    if (session == generation) warmed = true;
                }
            }
            Minecraft.getInstance().execute(() -> callback.accept(snapshot(session)));
        }, () -> Minecraft.getInstance().execute(() -> callback.accept(snapshot(session)))));
    }

    static synchronized Optional<VisualMesh.Asset> get(String origin, String hash) {
        return lookup(origin, hash).map(Entry::mesh);
    }

    static synchronized Optional<BytesHandle> getBytesHandle(String origin, String hash) {
        return lookup(origin, hash).map(entry -> new BytesHandle(entry.data()));
    }

    static void put(String origin, VisualMesh.Asset mesh) {
        if (!matches(origin)) return;
        persist(origin, new Entry(VisualMeshCodec.encode(mesh), mesh));
    }

    static void putBytes(String origin, byte[] data) {
        if (matches(origin) && archive(data)) persist(origin, new Entry(data.clone(), null));
    }

    static synchronized void resetSession() {
        scope = "";
        generation++;
        warmed = false;
        resident.clear();
        residentBundles.clear();
    }

    static synchronized List<String> meshResyncInventory(String origin) {
        if (!matches(origin)) return List.of();
        warmed = true;
        // A new scene snapshot must retransmit its mesh definitions. Resource archives
        // have independent integrity checks and must remain available to outstanding offers.
        for (String hash : resident.keys()) if (!residentBundles.contains(hash)) resident.remove(hash);
        return residentBundles.stream().sorted().toList();
    }

    private static synchronized long open(String origin) {
        if (!scope.equals(origin)) {
            resetSession();
            scope = origin;
        }
        return generation;
    }

    private static synchronized boolean matches(String origin) {
        return !scope.isEmpty() && scope.equals(origin);
    }

    private static synchronized boolean needsWarm(long session) {
        return session == generation && !warmed;
    }

    private static Optional<Entry> lookup(String origin, String hash) {
        return matches(origin) ? Optional.ofNullable(resident.get(hash)) : Optional.empty();
    }

    private static synchronized List<String> snapshot(long session) {
        if (session != generation) return List.of();
        return resident.keys().stream().sorted(Comparator.<String>comparingInt(hash ->
                residentBundles.contains(hash) ? 0 : 1).thenComparing(Comparator.naturalOrder())).toList();
    }

    private static void persist(String origin, Entry entry) {
        byte[] data = entry.data();
        String hash = VisualMeshAssembly.sha256(data);
        long session;
        synchronized (MeshCacheClient.class) {
            if (!matches(origin)) return;
            session = generation;
            retain(session, hash, entry);
        }
        if (pendingBytes.addAndGet(data.length) > MAX_PENDING_DISK_BYTES) {
            pendingBytes.addAndGet(-data.length);
            return;
        }
        disk.thenAccept(cache -> submit(() -> {
            try {
                if (cache == null) return;
                var evicted = cache.putScopedBytes(origin, data);
                synchronized (MeshCacheClient.class) {
                    if (session == generation) evicted.forEach(hashToRemove -> {
                        resident.remove(hashToRemove);
                        residentBundles.remove(hashToRemove);
                    });
                }
            } catch (IOException failure) {
                // The in-memory entry can still serve this session.
            } finally {
                pendingBytes.addAndGet(-data.length);
            }
        }, () -> pendingBytes.addAndGet(-data.length)));
    }

    private static synchronized void retain(long session, String hash, Entry entry) {
        if (session != generation || resident.containsKey(hash)) return;
        long weight = entry.data().length + 256L;
        if (entry.mesh() != null) {
            weight += entry.data().length + 512L + entry.mesh().parts().size() * 128L;
            for (var part : entry.mesh().parts())
                weight += part.vertices().size() * 32L + part.triangles().size() * 32L;
        }
        int size = (int) Math.min(Integer.MAX_VALUE, weight);
        // Meshes decoded from an archive can be reconstructed from it. Keep verified archives
        // ahead of those derived records, including between advertisement and server replay.
        boolean retained = resident.put(hash, entry, size, residentBundles::contains, residentBundles::remove);
        if (entry.mesh() == null) {
            if (!retained) retained = resident.put(hash, entry, size, ignored -> false, residentBundles::remove);
            if (retained) residentBundles.add(hash);
        }
    }

    private static boolean archive(byte[] data) {
        return data.length >= 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4;
    }

    private static void submit(Runnable task, Runnable rejected) {
        try { io.execute(task); }
        catch (RejectedExecutionException busy) { rejected.run(); }
    }
}
