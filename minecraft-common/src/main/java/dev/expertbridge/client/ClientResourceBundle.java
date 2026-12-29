package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipInputStream;

/** Bounded authenticated resource stream. Archives and their entries never touch disk in plaintext. */
final class ClientResourceBundle {
    private static final int MAX_PENDING_ASSEMBLIES = 2;
    private static final int MAX_REFERENCED_INSTALLS = 8;
    private static final int MAX_DOWNLOADED_INSTALLS = 3;
    private static final int MAX_ARCHIVE_ENTRIES = 2048;
    private static final int MAX_EXPANDED_BYTES = 32 * 1024 * 1024;
    private static final long MAX_REFERENCED_BYTES_PER_SESSION = MAX_REFERENCED_INSTALLS * 8L * 1024 * 1024;
    private static final long ASSEMBLY_IDLE_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
    private static final class Pending {
        final String hash, scope; final byte[] data; final int count, chunkBytes; int next;
        long lastProgress;
        Pending(VisualWire.ResourceChunk c, String scope) { hash=c.sha256(); this.scope=scope; data=new byte[c.totalBytes()]; count=c.count(); chunkBytes=c.chunkBytes(); }
        boolean duplicateFirst(VisualWire.ResourceChunk c, String incomingScope) {
            if (next < 1 || !scope.equals(incomingScope) || !hash.equals(c.sha256())
                    || data.length != c.totalBytes() || count != c.count() || chunkBytes != c.chunkBytes()) return false;
            return c.matchesArchive(data);
        }
    }
    private static final Map<String, Pending> pending = new HashMap<>();
    private record Installed(String hash, int definitions, Visuals.AudioBank audio) {}
    private record Installing(String scope, String namespace, String hash, long session) {}
    private static final class Attempt {
        final Installing key;
        volatile boolean cancelled;
        Visuals.AudioBank audio;
        boolean ownsCatalog;

        Attempt(Installing key) { this.key = key; }
        boolean active() { return !cancelled && key.session() == generation; }
    }
    private static final Map<String, Attempt> attempts = new HashMap<>();
    private static final SequencedMap<String, Installed> installed = new LinkedHashMap<>();
    private static final Set<Attempt> installing = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Map<String, Map<ActionId, Visuals.PreparedMeshAsset>> residentDefinitions = new HashMap<>();
    // A cache reference keeps the immutable archive alive until the single unpack worker reads it.
    // Downloaded archives hold fresh buffers and keep their previous admission limit.
    private static final Semaphore referencedInstalls = new Semaphore(MAX_REFERENCED_INSTALLS);
    private static final Semaphore downloadedInstalls = new Semaphore(MAX_DOWNLOADED_INSTALLS);
    private static final java.util.concurrent.ExecutorService worker = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
            java.util.concurrent.TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(MAX_REFERENCED_INSTALLS + MAX_DOWNLOADED_INSTALLS), r -> {
        var thread = new Thread(r, "ExpertBridge bundle unpack"); thread.setDaemon(true); return thread;
    });
    private static volatile long generation;
    private static long referencedBytes;
    static long chunksReceived, referencesReceived;
    private ClientResourceBundle() {}
    static void clear() {
        pending.clear();
        installed.clear();
        residentDefinitions.clear();
        attempts.clear();
        generation++;
        resetReferenceBudget();
        ClientResourcePacks.clear();
        ClientPcmBank.clear();
    }

    static Visuals.PreparedMeshAsset residentDefinition(ActionId id) {
        String key = id.value();
        int separator = key.indexOf(':');
        if (separator <= 0) return null;
        var catalog = residentDefinitions.get(key.substring(0, separator));
        return catalog == null ? null : catalog.get(id);
    }
    static boolean accept(VisualWire.Operation operation, long epoch, String scope) {
        return accept(operation, epoch, scope, System.nanoTime());
    }

    static boolean accept(VisualWire.Operation operation, long epoch, String scope, long now) {
        try {
            if (operation instanceof VisualWire.ResourceRelease release) {
                release(release.namespace(), release.sha256());
            } else if (operation instanceof VisualWire.ResourceReference ref) {
                referencesReceived++;
                if (acknowledgeInstalled(ref.namespace(), ref.sha256(), epoch, true)) return true;
                ClientResourcePacks.startLoading(ref.namespace(), ref.sha256(), "verify", 0, -1);
                var handle = MeshCacheClient.getBytesHandle(scope, ref.sha256());
                if (Boolean.getBoolean("expertbridge.lab"))
                    com.mojang.logging.LogUtils.getLogger().info("BRIDGE_CACHE_REFERENCE namespace={} hash={} hit={}",
                            ref.namespace(), ref.sha256(), handle.isPresent());
                if (handle.isEmpty()) { failed(ref.namespace(), ref.sha256(), generation); return false; }
                return installCached(ref.namespace(), ref.sha256(), handle.get(), epoch, scope);
            }
            if (operation instanceof VisualWire.ResourceChunk c) {
                chunksReceived++;
                if (acknowledgeInstalled(c.namespace(), c.sha256(), epoch, c.index() == 0)) return true;
                var p = pending.get(c.namespace());
                if (p != null && c.index() == 0 && now - p.lastProgress >= ASSEMBLY_IDLE_NANOS) {
                    pending.remove(c.namespace());
                    p = null;
                }
                if (p != null && c.index() == 0) return p.duplicateFirst(c, scope);
                if (p == null) {
                    if (c.index() != 0) return false;
                    // Starting a second stream must preserve the first stream while a slot is free.
                    if (pending.size() >= MAX_PENDING_ASSEMBLIES)
                        pending.values().removeIf(assembly -> now - assembly.lastProgress >= ASSEMBLY_IDLE_NANOS);
                    if (pending.size() >= MAX_PENDING_ASSEMBLIES) return false;
                    p = new Pending(c, scope); pending.put(c.namespace(), p);
                }
                if (!p.scope.equals(scope) || !p.hash.equals(c.sha256()) || p.data.length != c.totalBytes()
                        || p.count != c.count() || p.chunkBytes != c.chunkBytes() || p.next != c.index()) return false;
                c.copyToArchive(p.data);
                p.lastProgress = now;
                if (c.index() == 0)
                    ClientResourcePacks.startLoading(c.namespace(), c.sha256(), "download", c.payloadBytes(), p.data.length);
                else ClientResourcePacks.showLoading(c.namespace(), c.sha256(), "download", c.offset() + c.payloadBytes(), p.data.length);
                ClientResourcePacks.progress(c.namespace(), c.sha256());
                if (++p.next == p.count) {
                    pending.remove(c.namespace());
                    return install(c.namespace(), c.sha256(), p.data, epoch, p.scope);
                }
            } else if (operation instanceof VisualWire.AudioPlay p) ClientAudioBank.play(p.event(), p.dimension(), p.origin(), p.volume(), p.pitch());
            return true;
        } catch (RuntimeException invalid) { return false; }
    }

    private static void release(String namespace, String hash) {
        var assembly = pending.get(namespace);
        if (assembly != null && assembly.hash.equals(hash)) pending.remove(namespace);
        var attempt = attempts.get(namespace);
        if (attempt != null && attempt.key.hash().equals(hash)) {
            attempts.remove(namespace);
            attempt.cancelled = true;
            if (attempt.ownsCatalog) {
                residentDefinitions.remove(namespace);
                NativeVisualMesh.releaseCatalog(namespace);
            }
            if (attempt.audio != null) ClientAudioBank.release(attempt.audio);
        }
        var current = installed.get(namespace);
        if (current != null && current.hash().equals(hash)) installed.remove(namespace);
        ClientPcmBank.release(namespace, hash);
        ClientResourcePacks.release(namespace, hash);
        ClientResourcePacks.finishPlan(namespace, hash);
        ClientResourcePacks.finishLoading(namespace, hash);
    }

    static void guiPackRevoked(String namespace, String hash) {
        release(namespace, hash);
        ClientBridge.resourceReady(namespace, hash, false);
        ClientBridge.refreshResourceInventory();
    }
    private static boolean acknowledgeInstalled(String namespace, String hash, long epoch, boolean send) {
        var current = installed.get(namespace);
        if (current == null || !current.hash().equals(hash)) return false;
        if (send) {
            ClientResourcePacks.finishPlan(namespace, hash);
            ClientResourcePacks.finishLoading(namespace, hash);
            ClientBridge.resourceReady(namespace, hash, true);
            if (current.audio() != null) ClientAudioBank.acknowledge(current.audio(), epoch);
            ClientBridge.reportCatalog(namespace, hash, true, current.definitions());
        }
        return true;
    }

    private static boolean install(String namespace, String hash, byte[] data, long epoch, String scope) {
        return submitInstall(scope, namespace, hash, 0, attempt -> {
            var archive = MeshCacheClient.BytesHandle.verifyDownload(hash, data);
            if (archive == null) failed(attempt);
            else unpack(namespace, hash, archive, epoch, attempt, scope);
        });
    }
    private static boolean installCached(String namespace, String hash, MeshCacheClient.BytesHandle handle,
                                         long epoch, String scope) {
        ClientResourcePacks.progress(namespace, hash);
        return submitInstall(scope, namespace, hash, handle.size(),
                attempt -> unpack(namespace, hash, handle, epoch, attempt, scope));
    }
    private static boolean submitInstall(String scope, String namespace, String hash, int referenceBytes,
                                         java.util.function.Consumer<Attempt> task) {
        final long session = generation;
        var key = new Installing(scope, namespace, hash, session);
        var current = attempts.get(namespace);
        if (current != null && current.key.equals(key) && current.active()) return true;
        boolean reference = referenceBytes > 0;
        var slots = reference ? referencedInstalls : downloadedInstalls;
        if (!slots.tryAcquire()) {
            failed(namespace, hash, session);
            return false;
        }
        if (reference && !reserveReferenceBytes(session, referenceBytes)) {
            slots.release();
            failed(namespace, hash, session);
            return false;
        }
        var attempt = new Attempt(key);
        installing.add(attempt);
        try {
            worker.execute(() -> {
                try {
                    if (attempt.active()) task.accept(attempt);
                } finally {
                    installing.remove(attempt);
                    slots.release();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            installing.remove(attempt);
            slots.release();
            if (reference) releaseReferenceBytes(session, referenceBytes);
            failed(namespace, hash, session);
            return false;
        }
        if (current != null) current.cancelled = true;
        attempts.put(namespace, attempt);
        installed.remove(namespace);
        ClientResourcePacks.showLoading(namespace, hash, "verify", 0, -1);
        return true;
    }
    private static synchronized boolean reserveReferenceBytes(long session, int bytes) {
        if (session != generation || referencedBytes > MAX_REFERENCED_BYTES_PER_SESSION - bytes) return false;
        referencedBytes += bytes;
        return true;
    }
    private static synchronized void releaseReferenceBytes(long session, int bytes) {
        if (session == generation) referencedBytes -= bytes;
    }
    private static synchronized void resetReferenceBudget() {
        referencedBytes = 0;
    }
    private static void unpack(String namespace, String hash, MeshCacheClient.BytesHandle archive,
                               long epoch, Attempt attempt, String scope) {
        var cached = MeshCacheClient.catalog(scope, namespace, archive);
        if (cached != null) {
            installPrepared(namespace, hash, epoch, attempt, cached.meshes(), cached.definitions(),
                    Map.of(), Map.of(), null);
            return;
        }
        var meshes = new LinkedHashMap<String, VisualMesh.Asset>();
        // The proxy can request standalone mesh references by their rewritten ID.
        // On a direct connection a catalog is installed by its archive digest.
        boolean proxy = !scope.endsWith("\0standalone");
        var encodedMeshes = proxy ? new HashMap<String, byte[]>() : null;
        long[] encodedWeight = {0};
        var archiveMeshHashes = new HashMap<String, String>();
        var definitions = new LinkedHashMap<String, byte[]>();
        byte[][] manifest = {null};
        var audioEntries = new HashMap<String, byte[]>();
        var guiEntries = new LinkedHashMap<String, byte[]>();
        var mediaEntries = new LinkedHashMap<String, byte[]>();
        try {
            if (!readArchiveEntries(archive.openStream(), attempt::active, (path, encoded) -> {
                if (path.startsWith("audio/")) audioEntries.put(path.substring("audio/".length()), encoded);
                if (path.startsWith("assets/")) guiEntries.put(path, encoded);
                if (path.startsWith("media/")) mediaEntries.put(path, encoded);
                if (path.equals("manifest.tsv")) manifest[0] = encoded;
                if (path.startsWith("asset/") && path.endsWith(".asset")) definitions.put(path, encoded);
                if (!path.startsWith("mesh/") || !path.endsWith(".mesh")) return;
                if (encoded.length > VisualMesh.MAX_ENCODED_BYTES)
                    throw new IllegalArgumentException("Resource archive mesh budget");
                meshes.put(path, VisualMeshCodec.decode(encoded));
                if (proxy) encodedMeshes.put(path, encoded);
                encodedWeight[0] += encoded.length;
                archiveMeshHashes.put(path, VisualMeshAssembly.sha256(encoded));
            })) return;
        } catch (IOException | IllegalArgumentException bad) { failed(attempt); return; }
        if (!attempt.active()) return;
        Map<ActionId, Visuals.PreparedMeshAsset> preparedDefinitions = new LinkedHashMap<>();
        try {
            var checked = VisualCatalogArchive.validate(namespace, manifest[0], definitions,
                    (path, meshHash) -> meshHash.equals(archiveMeshHashes.get(path)) ? meshes.get(path) : null);
            for (var definition : checked) preparedDefinitions.put(definition.definition().id(), definition);
        } catch (IllegalArgumentException invalid) { failed(attempt); return; }
        var preparedMeshes = List.copyOf(meshes.values());
        final Map<net.minecraft.resources.Identifier, byte[]> guiPrepared;
        try { guiPrepared = ClientResourcePacks.prepare(namespace, guiEntries); }
        catch (RuntimeException invalid) { failed(attempt); return; }
        final Map<String, PcmAudio> mediaPrepared;
        try { mediaPrepared = ClientPcmBank.prepare(namespace, mediaEntries); }
        catch(RuntimeException invalid) { failed(attempt); return; }
        boolean hasAudio = audioEntries.containsKey("manifest.json");
        var audioPrepared = hasAudio ? ClientAudioBank.prepare(namespace, audioEntries) : null;
        if (hasAudio && audioPrepared == null) { failed(attempt); return; }
        if (inactive(attempt::active)) return;
        MeshCacheClient.putArchive(scope, archive);
        long weight = 256L + 2L * encodedWeight[0] + (manifest[0] == null ? 0 : manifest[0].length);
        for (var definition : definitions.values()) weight += 4L * definition.length + 256;
        for (var entry : meshes.entrySet()) {
            if (inactive(attempt::active)) return;
            var mesh = entry.getValue();
            if (proxy) {
                byte[] encoded = encodedMeshes.get(entry.getKey());
                String digest = archiveMeshHashes.get(entry.getKey());
                MeshCacheClient.rememberDerived(scope, digest, encoded, mesh);
                var scoped = new VisualMesh.Asset(VisualMeshAssembly.scopedMesh(mesh, digest), mesh.parts(), mesh.texture());
                byte[] scopedBytes = VisualMeshCodec.encode(scoped);
                MeshCacheClient.rememberDerived(scope, VisualMeshAssembly.sha256(scopedBytes), scopedBytes, scoped);
            }
            weight += 512L;
            for (var part : mesh.parts())
                weight += 128L + 48L * part.vertices().size() + 40L * part.triangles().size();
        }
        var catalog = new MeshCacheClient.Catalog(preparedMeshes, Map.copyOf(preparedDefinitions));
        if (!preparedMeshes.isEmpty() && audioEntries.isEmpty() && guiEntries.isEmpty() && mediaEntries.isEmpty()
                && weight <= Integer.MAX_VALUE && attempt.active())
            MeshCacheClient.rememberCatalog(scope, namespace, archive, catalog, (int) weight);
        installPrepared(namespace, hash, epoch, attempt, preparedMeshes, catalog.definitions(),
                guiPrepared, mediaPrepared, audioPrepared);
    }

    private static void installPrepared(String namespace, String hash, long epoch, Attempt attempt,
                                        List<VisualMesh.Asset> preparedMeshes,
                                        Map<ActionId, Visuals.PreparedMeshAsset> preparedDefinitions,
                                        Map<net.minecraft.resources.Identifier, byte[]> guiPrepared,
                                        Map<String, PcmAudio> mediaPrepared, ClientAudioBank.Prepared audioPrepared) {
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (!attempt.active()) return;
            try { ClientPcmBank.install(namespace, hash, mediaPrepared); }
            catch(RuntimeException invalid) { failed(attempt); return; }
            var audio = audioPrepared == null ? null : ClientAudioBank.install(audioPrepared);
            if (audioPrepared != null && audio == null) { failed(attempt); return; }
            attempt.audio = audio;
            if (audio != null) ClientBridge.send(new Wire.AudioBankReady(epoch, audio, true));
            ClientResourcePacks.install(namespace, hash, guiPrepared, attempt::active).whenCompleteAsync((unused, failure) -> {
                if (!attempt.active()) return;
                ClientBridge.resourceReady(namespace, hash, failure == null);
                if (failure == null) {
                    ClientBridge.queueResourceInventoryRefresh();
                    residentDefinitions.remove(namespace);
                    attempt.ownsCatalog = true;
                    NativeVisualMesh.warmCatalog(namespace, preparedMeshes,
                            (done, totalMeshes) -> ClientResourcePacks.showLoading(namespace, hash, "prepare", done, totalMeshes))
                            .whenComplete((ignored, warmupFailure) -> {
                        if (!attempt.active()) return;
                        if (warmupFailure == null && !preparedDefinitions.isEmpty())
                            residentDefinitions.put(namespace, preparedDefinitions);
                        if (warmupFailure == null) {
                            installed.putLast(namespace, new Installed(hash, preparedDefinitions.size(), audio));
                            if (installed.size() > 64) installed.pollFirstEntry();
                        }
                        ClientBridge.reportCatalog(namespace, hash, warmupFailure == null, preparedDefinitions.size());
                        ClientResourcePacks.finishLoading(namespace, hash);
                    });
                } else {
                    release(namespace, hash);
                }
            }, net.minecraft.client.Minecraft.getInstance());
        });
    }

    static boolean readArchiveEntries(InputStream archive, BooleanSupplier active,
                                      BiConsumer<String, byte[]> files) throws IOException {
        int entries = 0;
        int total = 0;
        var names = new HashSet<String>();
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(archive)) {
            while (true) {
                if (inactive(active)) return false;
                var entry = zip.getNextEntry();
                if (entry == null) break;
                if (inactive(active)) return false;
                String path = entry.getName();
                if (++entries > MAX_ARCHIVE_ENTRIES || !names.add(path) || path.length() > 256
                        || path.startsWith("/") || path.contains("\\") || path.contains(".."))
                    throw new IllegalArgumentException("Invalid resource archive entry");
                var encoded = new ByteArrayOutputStream();
                while (true) {
                    if (inactive(active)) return false;
                    int remaining = MAX_EXPANDED_BYTES - total;
                    int read = zip.read(buffer, 0, Math.min(buffer.length, remaining + 1));
                    if (read < 0) break;
                    total += read;
                    if (total > MAX_EXPANDED_BYTES)
                        throw new IllegalArgumentException("Resource archive expansion budget");
                    encoded.write(buffer, 0, read);
                }
                if (inactive(active)) return false;
                byte[] bytes = encoded.toByteArray();
                if (entry.isDirectory()) {
                    if (bytes.length != 0)
                        throw new IllegalArgumentException("Resource archive directory payload");
                } else files.accept(path, bytes);
            }
        }
        if (entries == 0) throw new IllegalArgumentException("Empty resource archive");
        return true;
    }

    private static boolean inactive(BooleanSupplier active) {
        return Thread.currentThread().isInterrupted() || !active.getAsBoolean();
    }

    private static void failed(Attempt attempt) {
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (!attempt.active()) return;
            attempt.cancelled = true;
            String namespace = attempt.key.namespace();
            String hash = attempt.key.hash();
            attempts.remove(namespace, attempt);
            ClientPcmBank.release(namespace, hash);
            ClientResourcePacks.finishPlan(namespace, hash);
            ClientResourcePacks.finishLoading(namespace, hash);
            ClientBridge.resourceReady(namespace, hash, false);
        });
    }
    private static void failed(String namespace, String hash, long session) {
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (session == generation) {
                ClientResourcePacks.finishPlan(namespace, hash);
                ClientResourcePacks.finishLoading(namespace, hash);
                ClientBridge.resourceReady(namespace, hash, false);
            }
        });
    }
}
