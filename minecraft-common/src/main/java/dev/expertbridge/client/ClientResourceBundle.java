package dev.expertbridge.client;

import dev.expertbridge.core.*;
import java.io.*;
import java.util.*;
import java.util.zip.ZipInputStream;

/** Bounded authenticated resource stream. Archives and their entries never touch disk in plaintext. */
final class ClientResourceBundle {
    private static final class Pending {
        final String hash; final byte[] data; final int count; int next;
        Pending(VisualWire.ResourceChunk c) { hash=c.sha256(); data=new byte[c.totalBytes()]; count=c.count(); }
    }
    private static final Map<String, Pending> pending = new HashMap<>();
    private static final java.util.concurrent.ExecutorService worker = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0, java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.ArrayBlockingQueue<>(2), r -> {
        var thread = new Thread(r, "ExpertBridge bundle unpack"); thread.setDaemon(true); return thread;
    });
    private static volatile long generation;
    static long chunksReceived, referencesReceived;
    private ClientResourceBundle() {}
    static void clear() { pending.clear(); generation++; ClientResourcePacks.clear(); ClientPcmBank.clear(); }
    static boolean accept(VisualWire.Operation operation, long epoch) {
        try {
            if (operation instanceof VisualWire.ResourceReference ref) {
                referencesReceived++;
                var data = MeshCacheClient.getBytes(ref.sha256());
                if (data.isEmpty()) { ClientBridge.resourceReady(ref.namespace(), ref.sha256(), false); return false; }
                return install(ref.namespace(), ref.sha256(), data.get(), epoch);
            }
            if (operation instanceof VisualWire.ResourceChunk c) {
                chunksReceived++;
                var p = pending.get(c.namespace());
                // A newer authenticated sequence with index zero explicitly restarts this namespace.
                // Duplicate/old epoch frames have already been rejected by ClientVisuals.
                if (p == null || c.index() == 0) {
                    if (c.index() != 0 || p == null && pending.size() >= 2) return false;
                    p = new Pending(c); pending.put(c.namespace(), p);
                }
                if (!p.hash.equals(c.sha256()) || p.data.length != c.totalBytes() || p.count != c.count() || p.next != c.index()) return false;
                System.arraycopy(c.bytes(), 0, p.data, c.index() * 16384, c.bytes().length);
                if (++p.next == p.count) {
                    pending.remove(c.namespace());
                    return install(c.namespace(), c.sha256(), p.data, epoch);
                }
            } else if (operation instanceof VisualWire.AudioPlay p) ClientAudioBank.play(p.event(), p.dimension(), p.origin(), p.volume(), p.pitch());
            return true;
        } catch (RuntimeException invalid) { return false; }
    }
    private static boolean install(String namespace, String hash, byte[] data, long epoch) {
        final long session = generation;
        try { worker.execute(() -> unpack(namespace, hash, data, epoch, session)); return true; }
        catch (java.util.concurrent.RejectedExecutionException busy) { ClientBridge.resourceReady(namespace, hash, false); return false; }
    }
    private static void unpack(String namespace, String hash, byte[] data, long epoch, long session) {
        if (!VisualMeshAssembly.sha256(data).equals(hash) || data.length < 4
                || data[0] != 'P' || data[1] != 'K' || data[2] != 3 || data[3] != 4) { failed(namespace, hash, session); return; }
        var meshes = new ArrayList<dev.expertbridge.api.VisualMesh.Asset>();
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
                if (!entry.getName().startsWith("mesh/") || !entry.getName().endsWith(".mesh")) continue;
                if (encoded.length > dev.expertbridge.api.VisualMesh.MAX_ENCODED_BYTES) { failed(namespace, hash, session); return; }
                meshes.add(VisualMeshCodec.decode(encoded));
            }
            if (entries == 0) { failed(namespace, hash, session); return; }
        } catch (IOException | IllegalArgumentException bad) { failed(namespace, hash, session); return; }
        if (session != generation) return;
        final Map<net.minecraft.resources.Identifier, byte[]> guiPrepared;
        try { guiPrepared = ClientResourcePacks.prepare(namespace, guiEntries); }
        catch (RuntimeException invalid) { failed(namespace, hash, session); return; }
        final Map<String, PcmAudio> mediaPrepared;
        try { mediaPrepared = ClientPcmBank.prepare(namespace, mediaEntries); }
        catch(RuntimeException invalid) { failed(namespace, hash, session); return; }
        var audioPrepared = ClientAudioBank.prepare(namespace, data);
        if (audioManifest && audioPrepared == null) { failed(namespace, hash, session); return; }
        MeshCacheClient.putBytes(data);
        for (var mesh : meshes) {
            MeshCacheClient.put(mesh);
            var scoped = new dev.expertbridge.api.VisualMesh.Asset(VisualMeshAssembly.scopedMesh(mesh), mesh.parts(), mesh.texture());
            MeshCacheClient.put(scoped);
        }
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (session != generation) return;
            try { ClientPcmBank.install(namespace, hash, mediaPrepared); }
            catch(RuntimeException invalid) { ClientBridge.resourceReady(namespace,hash,false); return; }
            var audio = audioPrepared == null ? null : ClientAudioBank.install(audioPrepared);
            if (audioPrepared != null && audio == null) { ClientBridge.resourceReady(namespace, hash, false); return; }
            if (audio != null) ClientBridge.send(new Wire.AudioBankReady(epoch, audio, true));
            ClientResourcePacks.install(namespace, guiPrepared).whenCompleteAsync((unused, failure) -> {
                if (session != generation) return;
                ClientBridge.resourceReady(namespace, hash, failure == null);
                if (failure == null) ClientBridge.refreshResourceInventory();
            }, net.minecraft.client.Minecraft.getInstance());
        });
    }
    private static void failed(String namespace, String hash, long session) {
        net.minecraft.client.Minecraft.getInstance().execute(() -> {
            if (session == generation) ClientBridge.resourceReady(namespace, hash, false);
        });
    }
}
