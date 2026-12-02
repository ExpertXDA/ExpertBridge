package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/** Optional resource-pack pigment in native skin UVs and a short clip-local cross section. */
final class ImprintMaterial {
    static final Identifier SECTION = asset("section");
    private record Lookup(Identifier texture, long checkedAt) {}
    private static final Map<Integer, Lookup> pigments = new HashMap<>();
    private static EntityModelSet modelSet;
    private static boolean sectionAvailable;
    private static final float[][] OUTLINE = {
            {-.265f, .101f}, {-.215f,.155f}, {.195f,.155f}, {.265f,.095f},
            {.265f,-.105f}, {.202f,-.155f}, {-.196f,-.155f}, {-.265f,-.100f}
    };

    private ImprintMaterial() {}

    private static Identifier asset(String name) {
        return Identifier.fromNamespaceAndPath("expertbridge","textures/entity/imprint/"+name+".png");
    }

    static Identifier forTint(EntityModelSet models,int rgb) {
        if(modelSet != models) { modelSet = models; pigments.clear(); }
        long now = System.nanoTime();
        var entry = pigments.get(rgb);
        if(entry != null && now-entry.checkedAt < 1_000_000_000L) return entry.texture;
        var resources = Minecraft.getInstance().getResourceManager();
        var texture = asset(String.format(Locale.ROOT,"tint_%06x",rgb));
        if(resources.getResource(texture).isEmpty()) texture=null;
        sectionAvailable=resources.getResource(SECTION).isPresent();
        if(pigments.size()>=64) pigments.clear();
        pigments.put(rgb,new Lookup(texture,now));
        return texture;
    }

    static boolean hasSection() { return sectionAvailable; }

    static float height(int phase,float progress) {
        float eased=progress*progress*(3-2*progress);
        return switch(phase) {
            case 0 -> .71f-.32f*eased;
            case 2 -> .39f+.32f*eased;
            case 3 -> .71f-.26f*eased;
            default -> .39f;
        };
    }

    static void section(int phase,float progress,float opacity,PoseStack.Pose pose,VertexConsumer out,int light) {
        float h=height(phase,progress);
        float half=.020f+(phase==0||phase==2?.010f*(float)Math.sin(progress*Math.PI):0);
        float span=phase>=3?Math.max(.018f,1-progress*progress):1;
        int color=(Math.round(238*opacity)<<24)|0xffffff;
        for(int i=0;i<OUTLINE.length;i++) {
            var a=OUTLINE[i];var b=OUTLINE[(i+1)%OUTLINE.length];
            // The far corner skips a beat. The double mark and the long hand stay visible in repose.
            if(i==5) continue;
            band(a[0]*span,a[1]*span,b[0]*span,b[1]*span,h,half,color,pose,out,light);
        }
        for(int i=0;i<3;i++) {
            float x=(-.14f+i*.084f)*span;
            float mark=i==2?.081f:.041f;
            float z=.158f*span;
            float y=h+.24f*x+.08f*z;
            vertex(pose,out,x-.009f,y+.027f,z,0,0,color,0,1,light);
            vertex(pose,out,x+.009f,y+.027f,z,1,0,color,0,1,light);
            vertex(pose,out,x+.012f,y+.027f+mark*span,z,1,1,color,0,1,light);
            vertex(pose,out,x-.004f,y+.027f+mark*span,z,0,1,color,0,1,light);
        }
    }

    private static void band(float x,float z,float x2,float z2,float h,float half,int color,
                             PoseStack.Pose pose,VertexConsumer out,int light) {
        float y=h+.24f*x+.08f*z, y2=h+.24f*x2+.08f*z2;
        float length=(float)Math.hypot(x2-x,z2-z);
        float nx=-(z2-z)/length,nz=(x2-x)/length;
        vertex(pose,out,x,y-half,z,0,1,color,nx,nz,light);
        vertex(pose,out,x2,y2-half,z2,1,1,color,nx,nz,light);
        vertex(pose,out,x2,y2+half,z2,1,0,color,nx,nz,light);
        vertex(pose,out,x,y+half,z,0,0,color,nx,nz,light);
    }

    private static void vertex(PoseStack.Pose pose,VertexConsumer out,float x,float y,float z,
                               float u,float v,int color,float nx,float nz,int light) {
        out.addVertex(pose,x,y,z).setColor(color).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,nx,0,nz);
    }
}
