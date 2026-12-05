package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;

import dev.expertbridge.api.*;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.MeshTexturePool;
import dev.expertbridge.core.MeshPoseClip;
import dev.expertbridge.core.VisualQuality;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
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

    private record Texture(Identifier id, boolean fractionalAlpha) {}
    private record Loaded(VisualMesh.Asset source, MeshTexturePool.Lease<Texture> lease, long geometryBytes) {
        Identifier texture() { return lease.resource().id(); }
    }
    private static final MeshTexturePool<Texture> textures = new MeshTexturePool<>(128,16*1024*1024);

    private static final Map<ActionId, Loaded> loaded = new HashMap<>();
    private static final Set<ActionId> failed = new HashSet<>();
    private record Face(VisualMesh.Vertex a, VisualMesh.Vertex b, VisualMesh.Vertex c, Vector3f normal) {}
    private record Geometry(List<Face> faces, Vector3fc[] extents, double radius) {}
    private record Prepared(String hash, NativeImage image, boolean fractionalAlpha,
                            Map<VisualMesh.Part, Geometry> geometry, Map<VisualMesh.Part, MeshPoseClip> clips,
                            Map<VisualMesh.Part, Double> clipRadii) implements AutoCloseable {
        @Override public void close() { image.close(); }
    }
    private record Pending(VisualMesh.Asset asset, long geometryBytes, CompletableFuture<Prepared> ready) {}
    private static final long GEOMETRY_BUDGET = 64L * 1024 * 1024;
    private static final int MAX_PENDING = 8;
    // The measured Arcane/Lovs set uses 368 IDs and a selected full Lux profile
    // adds 219. Geometry and texture residency retain independent byte limits.
    private static final int MAX_RESIDENT_MESHES = 640;
    private static final Map<String, Catalog> catalogs = new LinkedHashMap<>();
    private record Catalog(Map<ActionId, VisualMesh.Asset> meshes, CompletableFuture<Void> ready, long expires,
                           java.util.function.BiConsumer<Integer, Integer> progress) {}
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

    public static final class MeshDisplay extends Display.ItemDisplay {
        public Draw draw;
        public AABB visualBounds;
        public boolean reanchored;

        public MeshDisplay(ClientLevel level) {
            super(EntityType.ITEM_DISPLAY, level);
        }
        @Override public AABB getBoundingBoxForCulling() {
            return visualBounds == null ? super.getBoundingBoxForCulling() : visualBounds;
        }
        @Override public boolean affectedByCulling() {
            return visualBounds != null || super.affectedByCulling();
        }
        @Override public boolean shouldRenderAtSqrDistance(double distance) {
            // Arcane distance was already checked against the scaled geometry boundary.
            // Display's center-only 64-block limit would hide a large nearby shell.
            return visualBounds != null || super.shouldRenderAtSqrDistance(distance);
        }
    }

    public static void clear() {
        var cancelled = List.copyOf(catalogs.values());
        catalogs.clear();
        cancelled.forEach(catalog -> catalog.ready().completeExceptionally(new IllegalStateException("Expired visual session")));
        textures.clear(NativeVisualMesh::dispose);
        loaded.clear();
        pending.values().forEach(NativeVisualMesh::abandon);
        pending.clear();
        geometryBytes = pendingBytes = 0;
        geometry.clear();
        geometryOwners.clear();
        clips.clear();clipRadii.clear();
        MeshMaterials.clear();
        failed.clear();
    }

    public static void retain(Set<ActionId> ids) {
        for (var catalog : catalogs.values()) ids.addAll(catalog.meshes().keySet());
        var it = loaded.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!ids.contains(entry.getKey())) {
                releaseLoaded(entry.getValue());
                it.remove();
            }
        }
        pending.entrySet().removeIf(entry -> {
            if (ids.contains(entry.getKey())) return false;
            abandon(entry.getValue());
            return true;
        });
        failed.retainAll(ids);
    }

    static void forgetReplicaMesh(ActionId id) {
        if (catalogs.values().stream().anyMatch(catalog -> catalog.meshes().containsKey(id))) return;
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
        return Map.ofEntries(Map.entry("meshTextures", (long) textures.size()),
                Map.entry("meshAssets", (long) loaded.size()), Map.entry("meshGeometryCache", (long) geometry.size()),
                Map.entry("meshGeometryBytes", geometryBytes), Map.entry("meshTextureBytes", (long) textures.bytes()),
                Map.entry("meshPending", (long) pending.size()), Map.entry("meshPendingBytes", pendingBytes),
                Map.entry("meshPreparations", preparations), Map.entry("meshUploads", uploads),
                Map.entry("meshSubmitted", submitted), Map.entry("meshTriangles", triangles), Map.entry("meshRejected", rejected));
    }

    public static Draw resolve(VisualMesh.Asset asset, String key) {
        if (failed.contains(asset.id())) return null;
        var cached = loaded.get(asset.id());
        if (cached == null) {
            schedule(asset);
            return null;
        }
        if (cached.source() != asset && !cached.source().equals(asset)) return null;
        var part = cached.source().parts().stream().filter(p -> p.key().equals(key)).findFirst().orElse(null);
        if (part == null) return null;
        return new Draw(part, cached.texture(),null,0,null,null,VisualQuality.applies(asset.id()) && cached.lease().resource().fractionalAlpha());
    }

    private static void schedule(VisualMesh.Asset asset) {
        if (pending.containsKey(asset.id()) || pending.size() >= MAX_PENDING) return;
        if (loaded.size() + pending.size() >= MAX_RESIDENT_MESHES) return;
        long bytes = asset.parts().stream().mapToLong(part -> 192L + 48L * part.vertices().size() + 96L * part.triangles().size()).sum();
        if (geometryBytes + pendingBytes + bytes > GEOMETRY_BUDGET) return;
        var result = new CompletableFuture<Prepared>();
        try {
            prepareWorker.execute(() -> {
                if (result.isCancelled()) return;
                try {
                    Prepared prepared = prepare(asset);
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
                System.nanoTime() + 45_000_000_000L, progress);
        var replaced = catalogs.put(namespace, warmup);
        if (replaced != null) replaced.ready().completeExceptionally(new IllegalStateException("Catalog revision replaced"));
        if (!assets.isEmpty()) progress.accept(0, assets.size());
        return warmup.ready();
    }

    static void releaseCatalog(String namespace) {
        var catalog = catalogs.remove(namespace);
        if (catalog != null) catalog.ready().cancel(false);
    }

    static void warmCatalogs() {
        long now = System.nanoTime();
        for (var item : List.copyOf(catalogs.entrySet())) {
            Catalog catalog = item.getValue();
            if (catalog.ready().isDone()) continue;
            boolean failedWarmup = false;
            int count = 0;
            for (var mesh : catalog.meshes().values()) {
                var resident = loaded.get(mesh.id());
                if (failed.contains(mesh.id()) || resident != null && resident.source() != mesh && !resident.source().equals(mesh)) {
                    failedWarmup = true;
                    break;
                }
                if (resident != null) count++;
                else schedule(mesh);
            }
            if (!catalog.meshes().isEmpty()) catalog.progress().accept(count, catalog.meshes().size());
            if (count == catalog.meshes().size() && !failedWarmup) {
                catalog.ready().complete(null);
            } else if (failedWarmup || now - catalog.expires() >= 0) {
                catalogs.remove(item.getKey(), catalog);
                catalog.ready().completeExceptionally(new IllegalStateException("Mesh catalog preparation failed or exceeded residency budget"));
            }
        }
    }

    private static void abandon(Pending request) {
        if (!request.ready().cancel(false) && !request.ready().isCompletedExceptionally()) {
            Prepared prepared = request.ready().getNow(null);
            if (prepared != null) prepared.close();
        }
        pendingBytes -= request.geometryBytes();
    }

    /** Publish at most one prepared GPU texture/mesh per render frame. */
    static void uploadOne() {
        var entries = pending.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Pending request = entry.getValue();
            if (!request.ready().isDone()) continue;
            entries.remove();
            pendingBytes -= request.geometryBytes();
            Prepared prepared = null;
            try {
                prepared = request.ready().join();
                Prepared candidate = prepared;
                int bytes = candidate.image().getWidth() * candidate.image().getHeight() * 4;
                boolean[] transferred = {false};
                var lease = textures.acquire(candidate.hash(), bytes, () -> {
                    transferred[0] = true;
                    return upload(candidate);
                });
                if (transferred[0]) prepared = null;
                if (lease == null) {
                    failed.add(entry.getKey());
                    rejected++;
                    return;
                }
                loaded.put(entry.getKey(), new Loaded(request.asset(), lease, request.geometryBytes()));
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
            return;
        }
    }

    private static Prepared prepare(VisualMesh.Asset asset) {
        NativeImage image = null;
        try {
            byte[] png = asset.texture().bytes();
            String hash = VisualMeshAssembly.sha256(png);
            image = NativeImage.read(png);
            if(image.getWidth()!=asset.texture().width() || image.getHeight()!=asset.texture().height())
                throw new IllegalArgumentException("Decoded texture dimensions");
            boolean alpha=false;
            for(int y=0;y<image.getHeight()&&!alpha;y++) for(int x=0;x<image.getWidth();x++) {
                int value=image.getPixel(x,y)>>>24; if(value>0 && value<255) { alpha=true;break; }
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
            var ready = new Prepared(hash, image, alpha, baked, poses, radii);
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
        var texture = new DynamicTexture(() -> "ExpertBridge shared texture " + prepared.hash(), prepared.image());
        try {
            Minecraft.getInstance().getTextureManager().register(id, texture);
            return new Texture(id, prepared.fractionalAlpha());
        } catch (RuntimeException failure) {
            texture.close();
            throw failure;
        }
    }
    private static void dispose(Texture texture) {
        Minecraft.getInstance().getTextureManager().release(texture.id());MeshMaterials.release(texture.id());
    }

    private static Geometry bake(VisualMesh.Part source) {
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
        double radius = resident == null ? 7 : clipRadii.getOrDefault(part, resident.radius());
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
                                    var mixedNormal=blend>0 ? new Vector3f() : null;
                                    for (int i=0;i<baked.faces().size();i++) {
                                        var face=baked.faces().get(i);
                                        var other=next.faces().get(i);
                                        var normal=face.normal();
                                        if (mixedNormal!=null && other!=face) {
                                            mixedNormal.set(normal).lerp(other.normal(),blend);
                                            if(mixedNormal.lengthSquared()>.0001f) normal=mixedNormal.normalize();
                                        }
                                        vertex(consumer,pose,face.a(),other.a(),blend,normal,vertexLight,overlay,draw);
                                        vertex(consumer,pose,face.b(),other.b(),blend,normal,vertexLight,overlay,draw);
                                        vertex(consumer,pose,face.c(),other.c(),blend,normal,vertexLight,overlay,draw);
                                        vertex(consumer,pose,face.c(),other.c(),blend,normal,vertexLight,overlay,draw);
                                    }
                                    submitted++;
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

    private static void vertex(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            VisualMesh.Vertex v,
            VisualMesh.Vertex next, float t, Vector3f n,
            int light,
            int overlay,
            Draw draw) {
        float surfaceBrightness = 1;
        if (draw.surface() != null) {
            var surface = draw.surface();
            double phase = Math.TAU * (draw.age() * surface.cyclesPerSecond() - v.v() / surface.wavelength());
            double wave = .5 + .5 * Math.cos(phase);
            surfaceBrightness = (float) (surface.minBrightness() + (1 - surface.minBrightness()) * wave * wave);
        }
        int brightness = MeshMaterials.brightness(draw.material(), surfaceBrightness);
        int argb = draw.tint() == null ? Visuals.Tint.WHITE : draw.tint().argb();
        consumer.addVertex(pose, Math.fma(t,next.x()-v.x(),v.x()), Math.fma(t,next.y()-v.y(),v.y()), Math.fma(t,next.z()-v.z(),v.z()))
                .setColor(((argb >> 16) & 255) * brightness / 255, ((argb >> 8) & 255) * brightness / 255, (argb & 255) * brightness / 255, argb >>> 24)
                .setUv(t<.5f?v.u():next.u(), t<.5f?v.v():next.v())
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(pose, n.x, n.y, n.z);
    }
}
