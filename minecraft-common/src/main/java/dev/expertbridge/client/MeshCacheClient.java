package dev.expertbridge.client;

import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.core.AvatarAssetCache;
import dev.expertbridge.core.EncryptedMeshCache;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.VisualMeshCodec;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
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
        private final String hash;
        private final byte[] data;

        private BytesHandle(String hash, byte[] data) {
            this.hash = hash;
            this.data = data;
        }

        /** Takes ownership of the completed assembly. Consumers get read-only streams. */
        static BytesHandle verifyDownload(String hash, byte[] data) {
            return archive(data) && VisualMeshAssembly.sha256(data).equals(hash) ? new BytesHandle(hash, data) : null;
        }

        int size() { return data.length; }
        InputStream openStream() { return new ByteArrayInputStream(data); }
    }
    private static final AvatarAssetCache<Entry> resident = new AvatarAssetCache<>(900, 48 * 1024 * 1024);
    // Derived meshes share the lifetime of the verified archive. Keep decoded catalogs
    // inside a separate bounded budget, never write every mesh as a second encrypted file.
    record Catalog(List<VisualMesh.Asset> meshes, java.util.Map<dev.expertbridge.api.ActionId,
            dev.expertbridge.api.Visuals.PreparedMeshAsset> definitions) {}
    private static final AvatarAssetCache<Catalog> catalogs = new AvatarAssetCache<>(32, 32 * 1024 * 1024);
    private static final Set<String> residentBundles = new HashSet<>();
    private static final Set<String> verifiedOnDisk = new HashSet<>();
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
    private static String previousScope = "";
    private static long expires;

    private MeshCacheClient() {}

    static void inventory(String origin, Consumer<List<String>> callback) {
        long session = open(origin);
        if (origin.isEmpty()) {
            callback.accept(List.of());
            return;
        }
        if (!needsWarm(session)) {
            callback.accept(snapshot(session));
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
                            if (archive(bytes)) retainFromDisk(session, hash, new Entry(bytes, null));
                            else {
                                try {
                                    retainFromDisk(session, hash, new Entry(bytes, VisualMeshCodec.decode(bytes)));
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
        return lookup(origin, hash).filter(entry -> entry.mesh() == null)
                .map(entry -> new BytesHandle(hash, entry.data()));
    }

    static void put(String origin, VisualMesh.Asset mesh) {
        if (!matches(origin)) return;
        byte[] encoded = VisualMeshCodec.encode(mesh);
        persist(origin, VisualMeshAssembly.sha256(encoded), new Entry(encoded, mesh));
    }

    static synchronized Catalog catalog(String origin, String namespace, BytesHandle archive) {
        if (!matches(origin) || !residentBundles.contains(archive.hash)) return null;
        return catalogs.get(namespace + "/" + archive.hash);
    }

    static synchronized void rememberCatalog(String origin, String namespace, BytesHandle archive,
                                              Catalog catalog, int bytes) {
        if (matches(origin) && residentBundles.contains(archive.hash))
            catalogs.put(namespace + "/" + archive.hash, catalog, bytes, key -> false, key -> {});
    }

    static synchronized void rememberDerived(String origin, String hash, byte[] encoded, VisualMesh.Asset mesh) {
        if (!matches(origin) || resident.containsKey(hash)) return;
        retain(generation, hash, new Entry(encoded, mesh));
    }

    static void putArchive(String origin, BytesHandle archive) {
        persist(origin, archive.hash, new Entry(archive.data, null));
    }

    static synchronized void resetSession() {
        if (!scope.isEmpty()) {
            previousScope = scope;
            expires = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(2);
        }
        scope = "";
        generation++;
    }

    static synchronized void expire() {
        if (scope.isEmpty() && !previousScope.isEmpty() && System.nanoTime() >= expires) discard();
    }

    static synchronized void discard() {
        previousScope = "";
        warmed = false;
        resident.clear();
        catalogs.clear();
        residentBundles.clear();
        verifiedOnDisk.clear();
    }

    static synchronized List<String> meshResyncInventory(String origin, boolean reloadMeshes) {
        if (!matches(origin)) return List.of();
        warmed = true;
        // A failed scene frame can be a bad mesh reference. Lease expiry alone
        // leaves the verified meshes usable for the new scene snapshot.
        if (reloadMeshes) {
            catalogs.clear();
            for (String hash : resident.keys()) if (!residentBundles.contains(hash)) resident.remove(hash);
        }
        return snapshot(generation);
    }

    private static synchronized long open(String origin) {
        if (!scope.equals(origin)) {
            resetSession();
            if (!previousScope.equals(origin) || System.nanoTime() >= expires) discard();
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

    private static void persist(String origin, String hash, Entry entry) {
        byte[] data = entry.data();
        long session;
        synchronized (MeshCacheClient.class) {
            if (!matches(origin)) return;
            session = generation;
            retain(session, hash, entry);
            if (verifiedOnDisk.contains(hash)) return;
        }
        if (pendingBytes.addAndGet(data.length) > MAX_PENDING_DISK_BYTES) {
            pendingBytes.addAndGet(-data.length);
            return;
        }
        disk.thenAccept(cache -> submit(() -> {
            try {
                if (cache == null) return;
                synchronized (MeshCacheClient.class) {
                    if (session != generation || verifiedOnDisk.contains(hash)) return;
                }
                var evicted = cache.putScopedBytes(origin, data);
                synchronized (MeshCacheClient.class) {
                    if (session != generation) return;
                    if (!evicted.contains(hash)) verifiedOnDisk.add(hash);
                    verifiedOnDisk.removeAll(evicted);
                    evicted.forEach(hashToRemove -> {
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

    private static synchronized void retainFromDisk(long session, String hash, Entry entry) {
        if (session != generation) return;
        // The inventory has already verified the content referenced by this scope.
        verifiedOnDisk.add(hash);
        retain(session, hash, entry);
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
