package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;

import dev.expertbridge.api.*;
import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.MeshTexturePool;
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
import java.util.function.Consumer;

/** Render-thread owned consumer meshes. Only these generated textures are ever released. */
public final class NativeVisualMesh {
    private NativeVisualMesh() {}

    public record Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age,
                       Visuals.Material material, Visuals.Tint tint, boolean translucent) {
        public Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age, Visuals.Material material, Visuals.Tint tint) { this(part,texture,surface,age,material,tint,false); }
        public Draw(VisualMesh.Part part, Identifier texture) { this(part, texture, null, 0, null, null); }
        public Draw(VisualMesh.Part part, Identifier texture, Visuals.Surface surface, double age, Visuals.Material material) {
            this(part, texture, surface, age, material, null);
        }
    }

    private record Texture(Identifier id, boolean fractionalAlpha) {}
    private record Loaded(VisualMesh.Asset source, MeshTexturePool.Lease<Texture> lease) {
        Identifier texture() { return lease.resource().id(); }
    }
    private static final MeshTexturePool<Texture> textures = new MeshTexturePool<>(64,16*1024*1024);

    private static final Map<ActionId, Loaded> loaded = new HashMap<>();
    private static final Set<ActionId> failed = new HashSet<>();
    private record Face(VisualMesh.Vertex a, VisualMesh.Vertex b, VisualMesh.Vertex c, Vector3f normal) {}
    private record Geometry(List<Face> faces, Vector3fc[] extents, double radius) {}
    private static final Map<VisualMesh.Part, Geometry> geometry = new IdentityHashMap<>();
    private static final Map<VisualMesh.Part, Double> clipRadii=new IdentityHashMap<>();
    private static final Map<VisualMesh.Part, dev.expertbridge.core.MeshPoseClip> clips = new IdentityHashMap<>();
    private static long submitted, triangles, rejected;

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
        textures.clear(NativeVisualMesh::dispose);
        loaded.clear();
        geometry.clear();
        clips.clear();clipRadii.clear();
        MeshMaterials.clear();
        failed.clear();
    }

    public static void retain(Set<ActionId> ids) {
        var it = loaded.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!ids.contains(entry.getKey())) {
                textures.release(entry.getValue().lease(),NativeVisualMesh::dispose);
                entry.getValue().source().parts().forEach(part -> { geometry.remove(part); clips.remove(part); clipRadii.remove(part); });
                it.remove();
            }
        }
        failed.retainAll(ids);
    }

    public static Map<String, Long> diagnostics() {
        return Map.of(
                "meshTextures",
                (long) textures.size(),
                "meshAssets", (long) loaded.size(),
                "meshGeometryCache", (long) geometry.size(),
                "meshTextureBytes",
                (long) textures.bytes(),
                "meshSubmitted",
                submitted,
                "meshTriangles",
                triangles,
                "meshRejected",
                rejected);
    }

    public static Draw resolve(VisualMesh.Asset asset, String key) {
        var part = asset.parts().stream().filter(p -> p.key().equals(key)).findFirst().orElse(null);
        if (part == null || failed.contains(asset.id())) return null;
        var cached = loaded.get(asset.id());
        if (cached != null && !cached.source().equals(asset)) return null;
        if (cached == null) {
            int bytes = asset.texture().width() * asset.texture().height() * 4;
            if (loaded.size() >= VisualMeshAssembly.MAX_ASSETS) { rejected++; return null; }
            try {
                byte[] png=asset.texture().bytes();
                String hash=VisualMeshAssembly.sha256(png);
                var lease=textures.acquire(hash,bytes,()->loadTexture(asset,png,hash));
                if(lease==null) { rejected++; return null; }
                cached=new Loaded(asset,lease); loaded.put(asset.id(),cached);
                for(var source:asset.parts()){
                    var clip=dev.expertbridge.core.MeshPoseClip.read(asset,source);
                    if(clip!=null){
                        clips.put(source,clip);
                        clipRadii.put(source,clip.frames().stream().flatMap(partFrame->partFrame.vertices().stream())
                            .mapToDouble(v->Math.sqrt(v.x()*v.x()+v.y()*v.y()+v.z()*v.z())).max().orElse(0));
                    }
                }
            } catch (RuntimeException error) { failed.add(asset.id()); rejected++; return null; }
        }
        return new Draw(part, cached.texture(),null,0,null,null,VisualQuality.applies(asset.id()) && cached.lease().resource().fractionalAlpha());
    }

    private static Texture loadTexture(VisualMesh.Asset asset,byte[] png,String hash) {
        NativeImage image=null;DynamicTexture texture=null;
        try {
            image=NativeImage.read(png);
            if(image.getWidth()!=asset.texture().width() || image.getHeight()!=asset.texture().height())
                throw new IllegalArgumentException("Decoded texture dimensions");
            boolean alpha=false;
            for(int y=0;y<image.getHeight()&&!alpha;y++) for(int x=0;x<image.getWidth();x++) {
                int value=image.getPixel(x,y)>>>24; if(value>0 && value<255) { alpha=true;break; }
            }
            var id=Identifier.fromNamespaceAndPath("expertbridge","runtime_mesh/"+hash);
            texture=new DynamicTexture(()->"ExpertBridge shared texture "+hash,image);image=null;
            Minecraft.getInstance().getTextureManager().register(id,texture);texture=null;
            return new Texture(id,alpha);
        } catch(Exception error) {
            if(texture!=null) texture.close();if(image!=null) image.close();
            throw new IllegalArgumentException("Texture preparation failed",error);
        }
    }
    private static void dispose(Texture texture) {
        Minecraft.getInstance().getTextureManager().release(texture.id());MeshMaterials.release(texture.id());
    }

    private static Geometry geometry(VisualMesh.Part part) {
        return geometry.computeIfAbsent(part, source -> {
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
        });
    }

    static void bounds(MeshDisplay display, VisualPose pose, boolean enabled) {
        if (!enabled || display.draw == null) { display.visualBounds = null; return; }
        double radius = radius(display.draw.part(), pose);
        // Conservative sphere includes the native fixed-item transform at every rotation.
        display.visualBounds = AABB.ofSize(pose.position(), radius*2, radius*2, radius*2);
    }

    static double radius(VisualMesh.Part part, VisualPose pose) {
        var scale = pose.scale();
        return (clipRadii.getOrDefault(part,geometry(part).radius())+1)
                * Math.max(Math.abs(scale.x),Math.max(Math.abs(scale.y),Math.abs(scale.z)));
    }

    public static void extract(Display.ItemDisplay entity, ItemDisplayEntityRenderState state) {
        if (!(entity instanceof MeshDisplay display)) return;
        state.item.clear();
        var draw = display.draw;
        if (draw == null) return;
        var layer = state.item.newLayer();
        layer.setupSpecialModel(RENDERER, draw);
        layer.setUsesBlockLight(true);
        var extents = geometry(draw.part()).extents();
        layer.setExtents(() -> extents);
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
                    poses.pushPose();
                    poses.translate(.5, .5, .5);
                    poses.mulPose(Axis.YP.rotation((float) Math.PI));
                    var clip = clips.get(draw.part());
                    var sample = clip == null ? null : clip.sample(draw.age());
                    var baked = geometry(sample==null ? draw.part() : clip.frames().get(sample.first()));
                    var next = sample==null ? baked : geometry(clip.frames().get(sample.second()));
                    float blend = sample==null ? 0 : sample.weight();
                    int vertexLight=draw.material()!=null && draw.material().lighting()!=Visuals.Lighting.WORLD
                            ?net.minecraft.client.renderer.LightTexture.FULL_BRIGHT:light;
                    collector.submitCustomGeometry(
                            poses,
                            MeshMaterials.type(draw.texture(), draw.material(), draw.tint(),draw.translucent()),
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
                    poses.popPose();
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
