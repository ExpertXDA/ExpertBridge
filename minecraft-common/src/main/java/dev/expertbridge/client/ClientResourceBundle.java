package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipInputStream;

/** Bounded authenticated resource stream. Archives and their entries never touch disk in plaintext. */
final class ClientResourceBundle {
    private static final int MAX_REFERENCED_INSTALLS = 8;
    private static final int MAX_DOWNLOADED_INSTALLS = 3;
    private static final long MAX_REFERENCED_BYTES_PER_SESSION = MAX_REFERENCED_INSTALLS * 8L * 1024 * 1024;
    private static final long ASSEMBLY_IDLE_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
    private static final class Pending {
        final String hash, scope; final byte[] data; final int count; int next;
        long lastProgress = System.nanoTime();
        Pending(VisualWire.ResourceChunk c, String scope) { hash=c.sha256(); this.scope=scope; data=new byte[c.totalBytes()]; count=c.count(); }
        boolean duplicateFirst(VisualWire.ResourceChunk c, String incomingScope) {
            if (next < 1 || !scope.equals(incomingScope) || !hash.equals(c.sha256())
                    || data.length != c.totalBytes() || count != c.count()) return false;
            byte[] bytes = c.bytes();
            for (int i = 0; i < bytes.length; i++) if (data[i] != bytes[i]) return false;
            return true;
        }
    }
    private static final Map<String, Pending> pending = new HashMap<>();
    private record Installed(String hash, int definitions, Visuals.AudioBank audio) {}
    private record Installing(String scope, String namespace, String hash, long session) {}
    private static final SequencedMap<String, Installed> installed = new LinkedHashMap<>();
    private static final Set<Installing> installing = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Map<String, Map<ActionId, Visuals.PreparedMeshAsset>> residentDefinitions = new HashMap<>();
    // A cache reference holds an existing entry until the single unpack worker clones it.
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
        try {
            if (operation instanceof VisualWire.ResourceReference ref) {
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
                long now = System.nanoTime();
                if (c.index() == 0)
                    pending.values().removeIf(assembly -> now - assembly.lastProgress >= ASSEMBLY_IDLE_NANOS);
                var p = pending.get(c.namespace());
                if (p != null && c.index() == 0) return p.duplicateFirst(c, scope);
                if (p == null) {
                    if (c.index() != 0 || pending.size() >= 2) return false;
                    p = new Pending(c, scope); pending.put(c.namespace(), p);
                }
                if (!p.scope.equals(scope) || !p.hash.equals(c.sha256()) || p.data.length != c.totalBytes() || p.count != c.count() || p.next != c.index()) return false;
                byte[] bytes = c.bytes();
                int offset = c.index() * 16384;
                System.arraycopy(bytes, 0, p.data, offset, bytes.length);
                p.lastProgress = now;
                if (c.index() == 0)
                    ClientResourcePacks.startLoading(c.namespace(), c.sha256(), "download", bytes.length, p.data.length);
                else ClientResourcePacks.showLoading(c.namespace(), c.sha256(), "download", offset + bytes.length, p.data.length);
                ClientResourcePacks.progress(c.namespace(), c.sha256());
                if (++p.next == p.count) {
                    pending.remove(c.namespace());
                    return install(c.namespace(), c.sha256(), p.data, epoch, p.scope);
                }
            } else if (operation instanceof VisualWire.AudioPlay p) ClientAudioBank.play(p.event(), p.dimension(), p.origin(), p.volume(), p.pitch());
            return true;
        } catch (RuntimeException invalid) { return false; }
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
        return submitInstall(scope, namespace, hash, 0,
                session -> unpack(namespace, hash, data, epoch, session, scope));
    }
    private static boolean installCached(String namespace, String hash, MeshCacheClient.BytesHandle handle,
                                         long epoch, String scope) {
        ClientResourcePacks.progress(namespace, hash);
        return submitInstall(scope, namespace, hash, handle.size(),
                session -> unpack(namespace, hash, handle.copyForWorker(), epoch, session, scope));
    }
    private static boolean submitInstall(String scope, String namespace, String hash, int referenceBytes,
                                         java.util.function.LongConsumer task) {
        final long session = generation;
        var key = new Installing(scope, namespace, hash, session);
        if (!installing.add(key)) return true;
        boolean reference = referenceBytes > 0;
        var slots = reference ? referencedInstalls : downloadedInstalls;
        if (!slots.tryAcquire()) {
            installing.remove(key);
            failed(namespace, hash, session);
            return false;
        }
        if (reference && !reserveReferenceBytes(session, referenceBytes)) {
            slots.release();
            installing.remove(key);
            failed(namespace, hash, session);
            return false;
        }
        try {
            worker.execute(() -> {
                try {
                    if (session == generation) task.accept(session);
                } finally {
                    installing.remove(key);
                    slots.release();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            installing.remove(key);
            slots.release();
            if (reference) releaseReferenceBytes(session, referenceBytes);
            failed(namespace, hash, session);
            return false;
        }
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
    private static void unpack(String namespace, String hash, byte[] data, long epoch, long session, String scope) {
        if (!VisualMeshAssembly.sha256(data).equals(hash) || data.length < 4
                || data[0] != 'P' || data[1] != 'K' || data[2] != 3 || data[3] != 4) { failed(namespace, hash, session); return; }
        var meshes = new LinkedHashMap<String, VisualMesh.Asset>();
        var archiveMeshHashes = new HashMap<String, String>();
        var definitions = new LinkedHashMap<String, byte[]>();
        byte[] manifest = null;
        long total = 0;
        boolean audioManifest = false;
        var guiEntries = new LinkedHashMap<String, byte[]>();
        var mediaEntries = new LinkedHashMap<String, byte[]>();
        var names = new HashSet<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            int entries = 0;
            for (var entry=zip.getNextEntry(); entry!=null; entry=zip.getNextEntry()) {
                if (++entries > 2048 || !names.add(entry.getName()) || entry.getName().length() > 256 || entry.getName().startsWith("/") || entry.getName().contains("\\") || entry.getName().contains("..")) { failed(namespace, hash, session); return; }
                if (entry.isDirectory()) continue;
                if (entry.getName().equals("audio/manifest.json")) audioManifest = true;
                int remaining = (int)(32L * 1024 * 1024 - total);
                byte[] encoded = zip.readNBytes(remaining + 1);
                total += encoded.length;
                if (total > 32L * 1024 * 1024) { failed(namespace, hash, session); return; }
                if (entry.getName().startsWith("assets/")) guiEntries.put(entry.getName(), encoded);
                if (entry.getName().startsWith("media/")) mediaEntries.put(entry.getName(), encoded);
                String path = entry.getName();
                if (path.equals("manifest.tsv")) manifest = encoded;
                if (path.startsWith("asset/") && path.endsWith(".asset")) definitions.put(path, encoded);
                if (!path.startsWith("mesh/") || !path.endsWith(".mesh")) continue;
                if (encoded.length > VisualMesh.MAX_ENCODED_BYTES) { failed(namespace, hash, session); return; }
                meshes.put(path, VisualMeshCodec.decode(encoded));
                archiveMeshHashes.put(path, VisualMeshAssembly.sha256(encoded));
            }
            if (entries == 0) { failed(namespace, hash, session); return; }
        } catch (IOException | IllegalArgumentException bad) { failed(namespace, hash, session); return; }
        if (session != generation) return;
        Map<ActionId, Visuals.PreparedMeshAsset> preparedDefinitions = new LinkedHashMap<>();
        try {
            var checked = VisualCatalogArchive.validate(namespace, manifest, definitions,
                    (path, meshHash) -> meshHash.equals(archiveMeshHashes.get(path)) ? meshes.get(path) : null);
            for (var definition : checked) preparedDefinitions.put(definition.definition().id(), definition);
        } catch (IllegalArgumentException invalid) { failed(namespace, hash, session); return; }
        var preparedMeshes = List.copyOf(meshes.values());
        final Map<net.minecraft.resources.Identifier, byte[]> guiPrepared;
        try { guiPrepared = ClientResourcePacks.prepare(namespace, guiEntries); }
        catch (RuntimeException invalid) { failed(namespace, hash, session); return; }
        final Map<String, PcmAudio> mediaPrepared;
        try { mediaPrepared = ClientPcmBank.prepare(namespace, mediaEntries); }
        catch(RuntimeException invalid) { failed(namespace, hash, session); return; }
        var audioPrepared = ClientAudioBank.prepare(namespace, data);
        if (audioManifest && audioPrepared == null) { failed(namespace, hash, session); return; }
        MeshCacheClient.putBytes(scope, data);
        for (var mesh : preparedMeshes) {
            MeshCacheClient.put(scope, mesh);
            var scoped = new dev.expertbridge.api.VisualMesh.Asset(VisualMeshAssembly.scopedMesh(mesh), mesh.parts(), mesh.texture());
            MeshCacheClient.put(scope, scoped);
        }
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (session != generation) return;
            try { ClientPcmBank.install(namespace, hash, mediaPrepared); }
            catch(RuntimeException invalid) { failed(namespace, hash, session); return; }
            var audio = audioPrepared == null ? null : ClientAudioBank.install(audioPrepared);
            if (audioPrepared != null && audio == null) { failed(namespace, hash, session); return; }
            if (audio != null) ClientBridge.send(new Wire.AudioBankReady(epoch, audio, true));
            ClientResourcePacks.install(namespace, hash, guiPrepared).whenCompleteAsync((unused, failure) -> {
                if (session != generation) return;
                ClientBridge.resourceReady(namespace, hash, failure == null);
                if (failure == null) {
                    ClientBridge.refreshResourceInventory();
                    residentDefinitions.remove(namespace);
                    NativeVisualMesh.warmCatalog(namespace, preparedMeshes,
                            (done, totalMeshes) -> ClientResourcePacks.showLoading(namespace, hash, "prepare", done, totalMeshes))
                            .whenComplete((ignored, warmupFailure) -> {
                        if (session != generation) return;
                        if (warmupFailure == null && !preparedDefinitions.isEmpty())
                            residentDefinitions.put(namespace, Map.copyOf(preparedDefinitions));
                        if (warmupFailure == null) {
                            installed.putLast(namespace, new Installed(hash, preparedDefinitions.size(), audio));
                            if (installed.size() > 64) installed.pollFirstEntry();
                        }
                        ClientBridge.reportCatalog(namespace, hash, warmupFailure == null, preparedDefinitions.size());
                        ClientResourcePacks.finishLoading(namespace, hash);
                    });
                } else ClientResourcePacks.finishLoading(namespace, hash);
            }, net.minecraft.client.Minecraft.getInstance());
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
