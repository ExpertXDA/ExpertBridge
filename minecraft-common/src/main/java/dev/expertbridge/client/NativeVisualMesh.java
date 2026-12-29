package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;

import dev.expertbridge.api.*;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.MeshTexturePool;
import dev.expertbridge.core.MeshPoseClip;
import dev.expertbridge.core.MeshDetailLevels;
import dev.expertbridge.core.VisualQuality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;

import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/** Render-thread owned consumer meshes. Only these generated textures are ever released. */
public final class NativeVisualMesh {
    private NativeVisualMesh() {}

    public record Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age,
                       Visuals.Material material, Visuals.Tint tint, boolean translucent, UUID instance, String node) {
        public Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age,
                    Visuals.Material material, Visuals.Tint tint, boolean translucent) {
            this(part, texture, surface, age, material, tint, translucent, null, null);
        }
        public Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age, Visuals.Material material, Visuals.Tint tint) { this(part,texture,surface,age,material,tint,false); }
        public Draw(VisualMesh.Part part, Identifier texture) { this(part, texture, null, 0, null, null); }
        public Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age, Visuals.Material material) {
            this(part, texture, surface, age, material, null);
        }
    }

    private record Texture(Identifier id, String hash, boolean fractionalAlpha) {}
    private static final class Loaded {
        private final VisualMesh.Asset source;
        private final MeshTexturePool.Lease<Texture> lease;
        private final long geometryBytes;
        private final Map<String, Draw> groups;
        private final Map<String, List<MeshDetailLevels.Level>> details;
        private VisualMesh.Asset lastRequest;
        private boolean matchingRequest;

        Loaded(VisualMesh.Asset source, MeshTexturePool.Lease<Texture> lease, long geometryBytes,
               Map<String, List<MeshDetailLevels.Level>> details) {
            this.source = source;
            this.lease = lease;
            this.geometryBytes = geometryBytes;
            this.details = details;
            var texture = lease.resource();
            boolean translucent = VisualQuality.applies(source.id()) && texture.fractionalAlpha();
            var draws = new HashMap<String, Draw>();
            for (var part : source.parts())
                draws.put(part.key(), new Draw(part, texture.id(), null, 0, null, null, translucent));
            groups = Map.copyOf(draws);
        }

        Draw group(String key, double distanceSquared) {
            var levels = details.get(key);
            if (levels != null) {
                for (int i = levels.size() - 1; i >= 0; i--) {
                    var level = levels.get(i);
                    if (level.reaches(distanceSquared)) return groups.get(level.part().key());
                }
            }
            return groups.get(key);
        }

        boolean matches(VisualMesh.Asset asset) {
            if (source == asset) return true;
            if (lastRequest != asset) {
                lastRequest = asset;
                matchingRequest = source.equals(asset);
            }
            return matchingRequest;
        }

        VisualMesh.Asset source() { return source; }
        MeshTexturePool.Lease<Texture> lease() { return lease; }
        long geometryBytes() { return geometryBytes; }
    }
    private static final MeshTexturePool<Texture> textures = new MeshTexturePool<>(128,16*1024*1024);
    // The worker can skip decoding a resident PNG. Only the render thread acquires the lease.
    private static final Set<String> residentTextures = ConcurrentHashMap.newKeySet();
    private static final LongAdder textureDecodes = new LongAdder();

    private static final Map<ActionId, Loaded> loaded = new HashMap<>();
    private static final Map<ActionId, Loaded> standby = new LinkedHashMap<>();
    private static String standbyScope = "";
    private static long standbyUntil, standbyHits;
    private static final Set<ActionId> failed = new HashSet<>();
    private record Face(VisualMesh.Vertex a, VisualMesh.Vertex b, VisualMesh.Vertex c, Vector3f normal) {}
    record Geometry(List<Face> faces, Vector3fc[] extents, double radius) {}
    private record Prepared(String hash, NativeImage image, boolean fractionalAlpha,
                            Map<VisualMesh.Part, Geometry> geometry, Map<VisualMesh.Part, MeshPoseClip> clips,
                            Map<VisualMesh.Part, Double> clipRadii,
                            Map<String, List<MeshDetailLevels.Level>> details) implements AutoCloseable {
        @Override public void close() { if (image != null) image.close(); }
    }
    private record Pending(VisualMesh.Asset asset, long geometryBytes, CompletableFuture<Prepared> ready) {}
    private static final long GEOMETRY_BUDGET = 64L * 1024 * 1024;
    private static final int MAX_PENDING = 8;
    private static final int CATALOG_MESHES_PER_FRAME = 4;
    private static final long CATALOG_PUBLISH_BUDGET_NANOS = 750_000;
    // The measured Arcane/Lovs set uses 368 IDs and a selected full Lux profile
    // adds 219. Geometry and texture residency retain independent byte limits.
    private static final int MAX_RESIDENT_MESHES = 640;
    private static final Map<String, Catalog> catalogs = new LinkedHashMap<>();
    private record Catalog(Map<ActionId, VisualMesh.Asset> meshes, CompletableFuture<Void> ready, long expires,
                           java.util.function.BiConsumer<Integer, Integer> progress,
                           java.util.ArrayDeque<VisualMesh.Asset> waiting) {}
    private static final Map<ActionId, Pending> pending = new LinkedHashMap<>();
    private static final Executor prepareWorker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(MAX_PENDING), runnable -> {
                Thread thread = new Thread(runnable, "ExpertBridge mesh preparation");
                thread.setDaemon(true);
                return thread;
            });
    private static final Map<VisualMesh.Part, Geometry> geometry = new IdentityHashMap<>();
    private static final Map<VisualMesh.Part, Integer> geometryOwners = new IdentityHashMap<>();
    private static final Map<VisualMesh.Part, Double> clipRadii=new IdentityHashMap<>();
    private static final Map<VisualMesh.Part, MeshPoseClip> clips = new IdentityHashMap<>();
    private static long submitted, triangles, rejected, geometryBytes, pendingBytes, preparations, uploads;
    private static long detailSubmitted;

    public static final class MeshDisplay extends NativeWorldPackets.WorldItem {
        public Draw draw;
        public AABB visualBounds;
        public boolean reanchored;

        public MeshDisplay(ClientLevel level) {
            super(level);
        }
        @Override public AABB getBoundingBoxForCulling() {
            return visualBounds == null ? super.getBoundingBoxForCulling() : visualBounds;
        }
        @Override public boolean affectedByCulling() {
            return visualBounds != null || super.affectedByCulling();
        }
        @Override public boolean shouldRenderAtSqrDistance(double distance) {
            // ClientVisuals has already applied admission for the enclosing presentation.
            // A part can reach the viewer even when its origin is beyond the display's limit.
            return visualBounds != null || super.shouldRenderAtSqrDistance(distance);
        }
    }

    public static void clear() {
        var cancelled = List.copyOf(catalogs.values());
        catalogs.clear();
        catalogIds = retainedDynamicIds = Set.of();
        catalogWarmupPending = false;
        cancelled.forEach(catalog -> catalog.ready().completeExceptionally(new IllegalStateException("Expired visual session")));
        var scope = ClientBridge.cacheScope();
        if (!scope.isEmpty()) {
            if (!scope.equals(standbyScope)) discardStandby();
            standbyScope = scope;
            standbyUntil = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
            for (var entry : loaded.entrySet()) {
                var previous = standby.put(entry.getKey(), entry.getValue());
                if (previous != null) releaseLoaded(previous);
            }
        } else {
            loaded.values().forEach(NativeVisualMesh::releaseLoaded);
        }
        loaded.clear();
        pending.values().forEach(NativeVisualMesh::abandon);
        pending.clear();
        pendingBytes = 0;
        MeshMaterials.clear();
        failed.clear();
    }

    static void expireStandby() {
        if (!standby.isEmpty() && (System.nanoTime() >= standbyUntil
                || ClientBridge.active() && !standbyScope.equals(ClientBridge.cacheScope()))) discardStandby();
    }

    static void discardStandby() {
        standby.values().forEach(NativeVisualMesh::releaseLoaded);
        standby.clear();
        standbyScope = "";
    }

    private static boolean restore(VisualMesh.Asset asset) {
        if (standby.isEmpty()) return false;
        expireStandby();
        if (!ClientBridge.active()) return false;
        var saved = standby.remove(asset.id());
        if (saved == null) return false;
        if (!saved.matches(asset)) {
            releaseLoaded(saved);
            return false;
        }
        loaded.put(asset.id(), saved);
        standbyHits++;
        return true;
    }

    private static Set<ActionId> catalogIds = Set.of();
    private static Set<ActionId> retainedDynamicIds = Set.of();
    private static boolean catalogWarmupPending;

    private static void updateCatalogIds() {
        var all = new HashSet<ActionId>();
        for (var catalog : catalogs.values()) all.addAll(catalog.meshes().keySet());
        catalogIds = Set.copyOf(all);
    }

    public static void retain(Set<ActionId> ids) {
        if (retainedDynamicIds.equals(ids)) return;
        retainedDynamicIds = Set.copyOf(ids);
        pruneResidency();
    }

    private static void pruneResidency() {
        var ids = retainedDynamicIds;
        var it = loaded.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (ids.contains(entry.getKey()) || catalogIds.contains(entry.getKey())) continue;
            releaseLoaded(entry.getValue());
            it.remove();
        }
        pending.entrySet().removeIf(entry -> {
            if (ids.contains(entry.getKey()) || catalogIds.contains(entry.getKey())) return false;
            abandon(entry.getValue());
            return true;
        });
        failed.removeIf(id -> !ids.contains(id) && !catalogIds.contains(id));
    }

    static void forgetReplicaMesh(ActionId id) {
        if (catalogIds.contains(id)) return;
        var old = loaded.remove(id);
        if (old != null) releaseLoaded(old);
        var job = pending.remove(id);
        if (job != null) abandon(job);
        failed.remove(id);
    }

    private static void releaseLoaded(Loaded old) {
        textures.release(old.lease(), NativeVisualMesh::dispose);
        old.source().parts().forEach(part -> {
            int count = geometryOwners.getOrDefault(part, 1);
            if (count > 1) geometryOwners.put(part, count - 1);
            else {
                geometryOwners.remove(part);
                geometry.remove(part);
                clips.remove(part);
                clipRadii.remove(part);
            }
        });
        geometryBytes -= old.geometryBytes();
    }

    public static Map<String, Long> diagnostics() {
        return Map.ofEntries(Map.entry("standbyMeshes", (long) standby.size()), Map.entry("standbyHits", standbyHits),
                Map.entry("meshTextures", (long) textures.size()),
                Map.entry("meshAssets", (long) loaded.size()), Map.entry("meshGeometryCache", (long) geometry.size()),
                Map.entry("meshGeometryBytes", geometryBytes), Map.entry("meshTextureBytes", (long) textures.bytes()),
                Map.entry("meshPending", (long) pending.size()), Map.entry("meshPendingBytes", pendingBytes),
                Map.entry("meshPreparations", preparations), Map.entry("meshUploads", uploads),
                Map.entry("meshTextureDecodes", textureDecodes.sum()),
                Map.entry("meshDetailSubmitted", detailSubmitted),
                Map.entry("meshSubmitted", submitted), Map.entry("meshTriangles", triangles), Map.entry("meshRejected", rejected));
    }

    public static Draw resolve(VisualMesh.Asset asset, String key) {
        return resolve(asset, key, 0);
    }

    static Draw resolve(VisualMesh.Asset asset, String key, double distanceSquared) {
        if (failed.contains(asset.id())) return null;
        var cached = loaded.get(asset.id());
        if (cached == null && restore(asset)) cached = loaded.get(asset.id());
        if (cached == null) {
            schedule(asset);
            return null;
        }
        return cached.matches(asset) ? cached.group(key, distanceSquared) : null;
    }

    private static void schedule(VisualMesh.Asset asset) {
        schedule(asset, false);
    }

    private static void schedule(VisualMesh.Asset asset, boolean requireTexture) {
        if (pending.containsKey(asset.id()) || pending.size() >= MAX_PENDING) return;
        if (restore(asset)) return;
        if (loaded.size() + pending.size() >= MAX_RESIDENT_MESHES) return;
        long bytes = asset.parts().stream().mapToLong(part -> 192L + 48L * part.vertices().size() + 96L * part.triangles().size()).sum();
        if (geometryBytes + pendingBytes + bytes > GEOMETRY_BUDGET) discardStandby();
        if (geometryBytes + pendingBytes + bytes > GEOMETRY_BUDGET) return;
        var result = new CompletableFuture<Prepared>();
        try {
            prepareWorker.execute(() -> {
                if (result.isCancelled()) return;
                try {
                    Prepared prepared = prepare(asset, requireTexture);
                    if (!result.complete(prepared)) prepared.close();
                } catch (RuntimeException failure) {
                    result.completeExceptionally(failure);
                }
            });
            pending.put(asset.id(), new Pending(asset, bytes, result));
            pendingBytes += bytes;
            preparations++;
        } catch (RejectedExecutionException full) {
            // The next frame retries if the asset still has a live or prepared owner.
        }
    }

    static CompletionStage<Void> warmCatalog(String namespace, List<VisualMesh.Asset> entries,
                                              java.util.function.BiConsumer<Integer, Integer> progress) {
        if (entries.isEmpty() && !catalogs.containsKey(namespace)) return CompletableFuture.completedFuture(null);
        var assets = new LinkedHashMap<ActionId, VisualMesh.Asset>();
        for (var mesh : entries) {
            if (!mesh.id().value().startsWith(namespace + ":") || assets.putIfAbsent(mesh.id(), mesh) != null) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid mesh catalog ownership"));
            }
        }
        int pinned = assets.size();
        for (var entry : catalogs.entrySet()) if (!entry.getKey().equals(namespace)) pinned += entry.getValue().meshes().size();
        if (pinned > MAX_RESIDENT_MESHES || !catalogs.containsKey(namespace) && catalogs.size() >= 8) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Mesh catalog pin limit"));
        }
        var warmup = new Catalog(Collections.unmodifiableMap(assets), new CompletableFuture<>(),
                System.nanoTime() + 45_000_000_000L, progress, new java.util.ArrayDeque<>(assets.values()));
        var replaced = catalogs.put(namespace, warmup);
        updateCatalogIds();
        catalogWarmupPending = true;
        if (replaced != null) {
            pruneResidency();
            replaced.ready().completeExceptionally(new IllegalStateException("Catalog revision replaced"));
        }
        if (!assets.isEmpty()) progress.accept(0, assets.size());
        return warmup.ready();
    }

    static void releaseCatalog(String namespace) {
        var catalog = catalogs.remove(namespace);
        if (catalog != null) {
            updateCatalogIds();
            pruneResidency();
            catalog.ready().cancel(false);
        }
    }

    static void warmCatalogs() {
        if (!catalogWarmupPending) return;
        catalogWarmupPending = false;
        long now = System.nanoTime();
        for (var item : List.copyOf(catalogs.entrySet())) {
            Catalog catalog = item.getValue();
            if (catalog.ready().isDone()) continue;
            boolean failedWarmup = false;
            // Only inspect unfinished work. A ready mesh is pinned by catalogIds until
            // this catalog is replaced or released, so its geometry cannot disappear.
            var waiting = catalog.waiting();
            int previous = waiting.size();
            int remaining = previous;
            while (remaining-- > 0) {
                var mesh = waiting.removeFirst();
                var resident = loaded.get(mesh.id());
                if (failed.contains(mesh.id()) || resident != null && !resident.matches(mesh)) {
                    failedWarmup = true;
                    break;
                }
                if (resident != null) continue;
                waiting.addLast(mesh);
                if (pending.size() >= MAX_PENDING) break;
                schedule(mesh);
            }
            if (previous != waiting.size() && !failedWarmup)
                catalog.progress().accept(catalog.meshes().size() - waiting.size(), catalog.meshes().size());
            if (waiting.isEmpty() && !failedWarmup) {
                catalog.ready().complete(null);
            } else if (failedWarmup || now - catalog.expires() >= 0) {
                catalogs.remove(item.getKey(), catalog);
                updateCatalogIds();
                pruneResidency();
                catalog.ready().completeExceptionally(new IllegalStateException("Mesh catalog preparation failed or exceeded residency budget"));
            } else catalogWarmupPending = true;
        }
    }

    private static void abandon(Pending request) {
        if (!request.ready().cancel(false) && !request.ready().isCompletedExceptionally()) {
            Prepared prepared = request.ready().getNow(null);
            if (prepared != null) prepared.close();
        }
        pendingBytes -= request.geometryBytes();
    }

    static void publishPreparedMeshes() {
        if (pending.isEmpty()) return;
        if (!catalogWarmupPending) {
            publishNext(false);
            return;
        }
        long start = System.nanoTime();
        if (!publishNext(false)) return;
        // A catalog can publish more geometry when it reuses a texture already on the GPU.
        // Keep the existing limit of one new texture per frame and bound the extra render work.
        for (int published = 1; published < CATALOG_MESHES_PER_FRAME; published++) {
            if (System.nanoTime() - start >= CATALOG_PUBLISH_BUDGET_NANOS || !publishNext(true)) break;
        }
    }

    private static boolean publishNext(boolean reuseCatalogTexture) {
        var entries = pending.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Pending request = entry.getValue();
            if (!request.ready().isDone()) continue;
            if (reuseCatalogTexture && (!catalogIds.contains(entry.getKey()) || request.ready().isCompletedExceptionally()
                    || !residentTextures.contains(request.ready().getNow(null).hash()))) continue;
            entries.remove();
            pendingBytes -= request.geometryBytes();
            Prepared prepared = null;
            try {
                prepared = request.ready().join();
                Prepared candidate = prepared;
                var png = request.asset().texture();
                int bytes = png.width() * png.height() * 4;
                var lease = textures.acquireExisting(candidate.hash(), bytes);
                if (lease == null && (candidate.image() == null || reuseCatalogTexture)) {
                    // The last owner left during preparation. Decode on the worker and retry.
                    schedule(request.asset(), true);
                    return true;
                }
                if (lease == null) {
                    if (textures.bytes() + bytes > 16 * 1024 * 1024 || textures.size() >= 128) discardStandby();
                    prepared = null; // upload owns the image even when it fails
                    lease = textures.acquire(candidate.hash(), bytes, () -> upload(candidate));
                    if (lease == null) candidate.close(); // pool admission refused the upload
                }
                if (lease == null) {
                    failed.add(entry.getKey());
                    rejected++;
                    return true;
                }
                loaded.put(entry.getKey(), new Loaded(request.asset(), lease, request.geometryBytes(), candidate.details()));
                geometryBytes += request.geometryBytes();
                geometry.putAll(candidate.geometry());
                candidate.geometry().keySet().forEach(part -> geometryOwners.merge(part, 1, Integer::sum));
                clips.putAll(candidate.clips());
                clipRadii.putAll(candidate.clipRadii());
                uploads++;
            } catch (RuntimeException failure) {
                failed.add(entry.getKey());
                rejected++;
            } finally {
                if (prepared != null) prepared.close();
            }
            return true;
        }
        return false;
    }

    private static Prepared prepare(VisualMesh.Asset asset, boolean requireTexture) {
        NativeImage image = null;
        try {
            byte[] png = asset.texture().bytes();
            String hash = VisualMeshAssembly.sha256(png);
            boolean alpha=false;
            if (requireTexture || !residentTextures.contains(hash)) {
                textureDecodes.increment();
                image = NativeImage.read(png);
                if (image.getWidth() != asset.texture().width() || image.getHeight() != asset.texture().height())
                    throw new IllegalArgumentException("Decoded texture dimensions");
                for (int y = 0; y < image.getHeight() && !alpha; y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        int value = image.getPixel(x, y) >>> 24;
                        if (value > 0 && value < 255) {
                            alpha = true;
                            break;
                        }
                    }
                }
            }
            var baked = new IdentityHashMap<VisualMesh.Part, Geometry>();
            var poses = new IdentityHashMap<VisualMesh.Part, MeshPoseClip>();
            var radii = new IdentityHashMap<VisualMesh.Part, Double>();
            for (var part : asset.parts()) baked.put(part, bake(part));
            for (var part : asset.parts()) {
                MeshPoseClip clip = MeshPoseClip.read(asset, part);
                if (clip == null) continue;
                poses.put(part, clip);
                radii.put(part, clip.frames().stream().mapToDouble(frame -> baked.get(frame).radius()).max().orElse(0));
            }
            var details = MeshDetailLevels.index(asset, poses);
            for (var base : asset.parts()) {
                var levels = details.get(base.key());
                if (levels == null) continue;
                double radius = radii.getOrDefault(base, baked.get(base).radius());
                for (var level : levels) {
                    var part = level.part();
                    radius = Math.max(radius, radii.getOrDefault(part, baked.get(part).radius()));
                }
                radii.put(base, radius);
            }
            var ready = new Prepared(hash, image, alpha, baked, poses, radii, details);
            image = null;
            return ready;
        } catch(Exception error) {
            throw new IllegalArgumentException("Texture preparation failed",error);
        } finally {
            if (image != null) image.close();
        }
    }

    private static Texture upload(Prepared prepared) {
        var id = Identifier.fromNamespaceAndPath("expertbridge", "runtime_mesh/" + prepared.hash());
        DynamicTexture texture = null;
        try {
            texture = new DynamicTexture(() -> "ExpertBridge shared texture " + prepared.hash(), prepared.image());
            Minecraft.getInstance().getTextureManager().register(id, texture);
            residentTextures.add(prepared.hash());
            return new Texture(id, prepared.hash(), prepared.fractionalAlpha());
        } catch (RuntimeException failure) {
            if (texture == null) prepared.close();
            else texture.close();
            throw failure;
        }
    }
    private static void dispose(Texture texture) {
        residentTextures.remove(texture.hash());
        Minecraft.getInstance().getTextureManager().release(texture.id());MeshMaterials.release(texture.id());
    }

    static Geometry bake(VisualMesh.Part source) {
            var faces = new ArrayList<Face>(source.triangles().size());
            double radius = 0;
            var extents = new Vector3fc[source.vertices().size()];
            for (int i=0;i<extents.length;i++) {
                var v = source.vertices().get(i);
                extents[i] = new Vector3f(v.x(),v.y(),v.z());
                radius = Math.max(radius,Math.sqrt(v.x()*v.x()+v.y()*v.y()+v.z()*v.z()));
            }
            for (var triangle : source.triangles()) {
                var a=source.vertices().get(triangle.a()); var b=source.vertices().get(triangle.b()); var c=source.vertices().get(triangle.c());
                var normal=new Vector3f(b.x()-a.x(),b.y()-a.y(),b.z()-a.z())
                        .cross(c.x()-a.x(),c.y()-a.y(),c.z()-a.z()).normalize();
                faces.add(new Face(a,b,c,normal));
            }
            return new Geometry(List.copyOf(faces),extents,radius);
    }

    static void bounds(MeshDisplay display, VisualPose pose, boolean enabled) {
        if (!enabled || display.draw == null) { display.visualBounds = null; return; }
        double radius = radius(display.draw.part(), pose);
        // Conservative sphere includes the native fixed-item transform at every rotation.
        display.visualBounds = AABB.ofSize(pose.position(), radius*2, radius*2, radius*2);
    }

    static double radius(VisualMesh.Part part, VisualPose pose) {
        var scale = pose.scale();
        Geometry resident = geometry.get(part);
        double radius = 7;
        if (resident != null) {
            Double clipRadius = clipRadii.get(part);
            radius = clipRadius == null ? resident.radius() : clipRadius;
        }
        return (radius + 1)
                * Math.max(Math.abs(scale.x),Math.max(Math.abs(scale.y),Math.abs(scale.z)));
    }

    public static void extract(Display.ItemDisplay entity, ItemDisplayEntityRenderState state) {
        if (!(entity instanceof MeshDisplay display)) return;
        state.item.clear();
        var draw = display.draw;
        if (display.isRemoved() || draw == null) return;
        // Secondary render passes can extract the display after its mesh has been retired.
        var resident = geometry.get(draw.part());
        if (resident == null) return;
        var layer = state.item.newLayer();
        layer.setupSpecialModel(RENDERER, draw);
        layer.setUsesBlockLight(true);
        layer.setExtents(resident::extents);
    }

    static void submitLocal(Draw draw, PoseStack poses, SubmitNodeCollector collector, int light) {
        poses.pushPose();
        try {
            // The shared special model compensates the native ItemDisplay's centre and half turn.
            // Here the incoming matrix already lives at the exact hand socket.
            poses.mulPose(Axis.YP.rotation((float) Math.PI));
            poses.translate(-.5, -.5, -.5);
            RENDERER.submit(draw, ItemDisplayContext.NONE, poses, collector, light,
                    net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, false, 0);
        } finally {
            poses.popPose();
        }
    }

    private static final SpecialModelRenderer<Draw> RENDERER =
            new SpecialModelRenderer<>() {
                public void submit(
                        Draw draw,
                        ItemDisplayContext context,
                        PoseStack poses,
                        SubmitNodeCollector collector,
                        int light,
                        int overlay,
                        boolean foil,
                        int outline) {
                    if (draw == null) return;
                    // Render state may outlive the geometry it referenced at extraction time.
                    var resident = geometry.get(draw.part());
                    if (resident == null) return;
                    var clip = clips.get(draw.part());
                    var sample = clip == null ? null : clip.sample(draw.age());
                    var baked = sample == null ? resident : geometry.get(clip.frames().get(sample.first()));
                    var next = sample == null ? baked : geometry.get(clip.frames().get(sample.second()));
                    if (baked == null || next == null) return;
                    float blend = sample == null ? 0 : sample.weight();
                    var link = draw.instance() == null ? null : ClientMultimedia.video();
                    var view = link == null ? null : link.meshScreen(draw.instance(), draw.node());
                    var video = view == null ? null : ClientMultimediaVideo.VIEWS.request(new UiLiveVideo(view.channel(), view.source()));
                    var texture = video == null ? draw.texture() : video.texture();
                    int vertexLight=draw.material()!=null && draw.material().lighting()!=Visuals.Lighting.WORLD
                            ?net.minecraft.client.renderer.LightTexture.FULL_BRIGHT:light;
                    poses.pushPose();
                    try {
                        poses.translate(.5, .5, .5);
                        poses.mulPose(Axis.YP.rotation((float) Math.PI));
                        collector.submitCustomGeometry(
                                poses,
                                MeshMaterials.type(texture, draw.material(), draw.tint(), video == null && draw.translucent()),
                                (pose, consumer) -> {
                                    emitGeometry(pose, consumer, baked, next, blend, vertexLight, overlay, draw);
                                    if (outline != 0) {
                                        var outlines = Minecraft.getInstance().renderBuffers().outlineBufferSource();
                                        outlines.setColor(outline);
                                        emitGeometry(pose, outlines.getBuffer(RenderTypes.outline(texture)),
                                                baked, next, blend, vertexLight, overlay, draw);
                                    }
                                    submitted++;
                                    if (draw.part().key().startsWith("lod/")) detailSubmitted++;
                                    triangles += draw.part().triangles().size();
                                });
                    } finally {
                        poses.popPose();
                    }
                }

                public void getExtents(Consumer<Vector3fc> output) {
                    output.accept(new Vector3f(-4));
                    output.accept(new Vector3f(4));
                }

                public Draw extractArgument(ItemStack stack) {
                    return null;
                }
            };

    static void emitGeometry(PoseStack.Pose pose, VertexConsumer consumer, Geometry baked, Geometry next,
                             float blend, int light, int overlay, Draw draw) {
        var faceNormal = new Vector3f();
        var transformedNormal = new Vector3f();
        var position = new Vector3f();
        var matrix = pose.pose();
        var surface = draw.surface();
        double cycles = surface == null ? 0 : draw.age() * surface.cyclesPerSecond();
        int argb = draw.tint() == null ? Visuals.Tint.WHITE : draw.tint().argb();
        int baseColor = litColor(argb, MeshMaterials.brightness(draw.material(), 1));
        var faces = baked.faces();
        var nextFaces = next.faces();
        for (int i = 0; i < faces.size(); i++) {
            var face = faces.get(i);
            var other = nextFaces.get(i);
            var normal = face.normal();
            if (blend > 0 && other != face) {
                faceNormal.set(normal).lerp(other.normal(), blend);
                if (faceNormal.lengthSquared() > .0001f) normal = faceNormal.normalize();
            }
            pose.transformNormal(normal, transformedNormal);
            // The native entity buffer consumes quads with a repeated third vertex for each triangle.
            emitVertex(consumer, matrix, position, transformedNormal, face.a(), other.a(), blend,
                    color(draw, surface, cycles, argb, baseColor, face.a()), light, overlay, false);
            emitVertex(consumer, matrix, position, transformedNormal, face.b(), other.b(), blend,
                    color(draw, surface, cycles, argb, baseColor, face.b()), light, overlay, false);
            emitVertex(consumer, matrix, position, transformedNormal, face.c(), other.c(), blend,
                    color(draw, surface, cycles, argb, baseColor, face.c()), light, overlay, true);
        }
    }

    private static int color(Draw draw, Visuals.Surface surface, double cycles, int argb,
                             int baseColor, VisualMesh.Vertex vertex) {
        if (surface == null) return baseColor;
        double wave = .5 + .5 * Math.cos(Math.TAU * (cycles - vertex.v() / surface.wavelength()));
        float brightness = (float) (surface.minBrightness() + (1 - surface.minBrightness()) * wave * wave);
        return litColor(argb, MeshMaterials.brightness(draw.material(), brightness));
    }

    private static int litColor(int argb, int brightness) {
        int red = ((argb >> 16) & 255) * brightness / 255;
        int green = ((argb >> 8) & 255) * brightness / 255;
        int blue = (argb & 255) * brightness / 255;
        return (argb & 0xFF000000) | (red << 16) | (green << 8) | blue;
    }

    private static void emitVertex(VertexConsumer consumer, org.joml.Matrix4fc matrix, Vector3f position, Vector3f normal,
                                   VisualMesh.Vertex v, VisualMesh.Vertex next, float blend,
                                   int color, int light, int overlay, boolean repeat) {
        matrix.transformPosition(Math.fma(blend, next.x() - v.x(), v.x()),
                Math.fma(blend, next.y() - v.y(), v.y()), Math.fma(blend, next.z() - v.z(), v.z()), position);
        var uv = blend < .5f ? v : next;
        consumer.addVertex(position.x, position.y, position.z, color, uv.u(), uv.v(), overlay, light,
                normal.x, normal.y, normal.z);
        if (repeat) consumer.addVertex(position.x, position.y, position.z, color, uv.u(), uv.v(), overlay, light,
                normal.x, normal.y, normal.z);
    }
}
