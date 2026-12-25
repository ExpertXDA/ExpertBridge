package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import dev.expertbridge.api.PlayerImprint;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.player.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shared Fabric/NeoForge deferred renderer. An entire ghost always uses one coherent clip time. */
public final class PlayerImprintRenderer {
    private PlayerImprintRenderer(){}
    private record State(PlayerSkin skin,PlayerImprint clip,PlayerImprint previous,double elapsed,double lastAge,float yaw,ImprintDisplay node){}
    private record Joint(Vector3f pivot,Quaternionf rotation,Vector3f scale){}
    private static final Map<DisplayEntityRenderState,State> states=new WeakHashMap<>();
    private static EntityModelSet owner;
    private static ImprintSkinMesh wide,slim;
    private static ModelPart cape;

    public static void extract(Display.ItemDisplay entity,ItemDisplayEntityRenderState state,float partial) {
        NativePoseHistory.extract(entity,state);
        if(!(entity instanceof ImprintDisplay imprint)||imprint.clip==null){states.remove(state);ClientSceneExtensions.clear(state);return;}
        ClientSceneExtensions.capture(state,new ClientSceneExtensions.Imprint(imprint.getUUID(),imprint.skin(),imprint.clip,imprint.getYRot()));
        double now=entity.level().getGameTime()+partial;
        states.put(state,new State(imprint.skin(),imprint.clip,imprint.previous,now-imprint.start,now-imprint.previousStart,entity.getYRot(),imprint));
    }
    public static boolean submit(DisplayEntityRenderState entity,PoseStack stack,SubmitNodeCollector collector) {
        return submit(entity,stack,collector,null);
    }
    public static boolean submit(DisplayEntityRenderState entity,PoseStack stack,SubmitNodeCollector collector,net.minecraft.client.renderer.state.CameraRenderState camera) {
        if(ClientSceneExtensions.submit(entity,stack,collector,camera))return true;
        if(NativePoseHistory.submit(entity,stack,collector))return true;
        State s=states.get(entity);if(s==null)return false;
        var models=Minecraft.getInstance().getEntityModels();
        if(owner!=models){
            wide=new ImprintSkinMesh(models,false);slim=new ImprintSkinMesh(models,true);
            cape=models.bakeLayer(ModelLayers.PLAYER_CAPE).getChild("body").getChild("cape");
            owner=models;
        }
        var mesh=s.skin.model()==PlayerModelType.SLIM?slim:wide;
        var material=ImprintMaterial.forTint(models,s.clip.rgb());
        s.node.pigmentSubmitted=false;
        s.node.sectionSubmitted=false;
        double age=Math.max(0,s.elapsed);
        float progress=(float)Math.clamp((s.clip.phaseAge()+age)/Math.max(1,s.clip.phaseAge()+s.clip.duration()),0,1);
        float envelope=switch(s.clip.phase()){case 0->.2f+.8f*smooth(progress);case 3,4->1-smooth(progress);default->1;};
        if(envelope<=.005f)return true;
        stack.pushPose();stack.mulPose(Axis.YP.rotationDegrees(-s.yaw));
        int copies=0;
        for(int echo=s.clip.trailCount();echo>=0;echo--) {
            double delay=echo*s.clip.trailDelay();
            double t=age-delay;
            var clip=s.clip;
            if(t<0 && s.previous!=null){clip=s.previous;t=s.lastAge-delay;}
            float opacity=s.clip.alpha()*envelope*(echo==0?1f:.34f/(.7f+echo*.55f));
            if(echo!=0&&s.clip.phase()==2)opacity*=smooth((float)Math.min(1,age/5));
            if(opacity<.005f)continue;
            copies++;
            Joint[] joints=sample(clip,Math.max(0,t));
            int color=tinted(s.clip.rgb(),opacity,echo==0?.55f:.78f);
            double offset=echo*.105;
            stack.pushPose();stack.translate(offset*.28,offset*.12,-offset);
            int parts=s.clip.skin().parts();
            int light=net.minecraft.client.renderer.LightTexture.FULL_BRIGHT;
            var renderType=RenderTypes.entityTranslucent(s.skin.body().texturePath());
            collector.submitCustomGeometry(stack,renderType,(pose,vc)->draw(mesh,parts,joints,color,light,pose,vc,false));
            if(material!=null && echo==0) {
                s.node.pigmentSubmitted=true;
                s.node.sectionSubmitted=ImprintMaterial.hasSection();
                int pigment=tinted(0xffffff,envelope*.95f,0);
                collector.submitCustomGeometry(stack,RenderTypes.entityTranslucent(material),
                        (pose,vc)->draw(mesh,parts,joints,pigment,light,pose,vc,true));
                var body=joints[1];
                stack.pushPose();stack.translate(body.pivot.x,body.pivot.y,body.pivot.z);
                stack.mulPose(body.rotation);stack.scale(body.scale.x,body.scale.y,body.scale.z);
                if(ImprintMaterial.hasSection()) collector.submitCustomGeometry(stack,RenderTypes.entityTranslucent(ImprintMaterial.SECTION),
                        (pose,vc)->ImprintMaterial.section(s.clip.phase(),progress,envelope,pose,vc,light));
                stack.popPose();
            }
            if((parts & 1)!=0 && s.skin.cape()!=null) {
                // The native cape is authored at the shoulders of the torso whose transmitted pivot is at the hips.
                var body=joints[1];stack.pushPose();stack.translate(body.pivot.x,body.pivot.y,body.pivot.z);
                stack.mulPose(body.rotation);stack.scale(body.scale.x,body.scale.y,body.scale.z);
                stack.translate(0,.75,0);stack.mulPose(Axis.XP.rotationDegrees(180));
                stack.mulPose(Axis.XP.rotationDegrees(6));
                collector.submitModelPart(cape,stack,RenderTypes.entityTranslucent(s.skin.cape().texturePath()),light,
                        OverlayTexture.NO_OVERLAY,null,color,null);
                stack.popPose();
            }
            stack.popPose();
        }
        stack.popPose();s.node.submissions++;s.node.submittedCopies=copies;return true;
    }
    private static int tinted(int tint,float alpha,float amount) {
        int r=(int)(255*(1-amount)+(tint>>16&255)*amount),g=(int)(255*(1-amount)+(tint>>8&255)*amount),b=(int)(255*(1-amount)+(tint&255)*amount);
        return (Math.round(Math.clamp(alpha,0,1)*255)<<24)|(r<<16)|(g<<8)|b;
    }
    private static float smooth(float x){return x*x*(3-2*x);}
    private static Joint[] sample(PlayerImprint clip,double age) {
        int a=0;while(a+1<clip.count()&&clip.time(a+1)<=age)a++;
        int b=Math.min(a+1,clip.count()-1);
        float t=a==b?0:(float)Math.clamp((age-clip.time(a))/(clip.time(b)-clip.time(a)),0,1);
        var joints=new Joint[PlayerImprint.BONES.size()];
        for(int i=0;i<joints.length;i++) {
            var p=vec(clip,a,i,0).lerp(vec(clip,b,i,0),t);
            var r=quat(clip,a,i).slerp(quat(clip,b,i),t);
            joints[i]=new Joint(p,r,vec(clip,a,i,7).lerp(vec(clip,b,i,7),t));
        }
        return joints;
    }
    private static Vector3f vec(PlayerImprint c,int k,int bone,int i){return new Vector3f(c.value(k,bone,i),c.value(k,bone,i+1),c.value(k,bone,i+2));}
    private static Quaternionf quat(PlayerImprint c,int k,int i){return new Quaternionf(c.value(k,i,3),c.value(k,i,4),c.value(k,i,5),c.value(k,i,6)).normalize();}
    private static void draw(ImprintSkinMesh mesh,int parts,Joint[] joints,int color,int light,PoseStack.Pose pose,VertexConsumer consumer,boolean material) {
        var point=new Vector3f();var blend=new Vector3f();var normal=new Vector3f();var n2=new Vector3f();
        float freedom = ImprintSkinMesh.shoulderFreedom(joints[0].rotation.transform(new Vector3f(0,1,0))
                .dot(joints[1].rotation.transform(new Vector3f(0,1,0))));
        for(var face:mesh.quads()){
            int mask=face.mask();
            if(mask!=0 && (parts&mask)==0)continue;
            if(material && mask==0 && (parts&ImprintSkinMesh.wearMask(face.vertices()[0].a()))!=0)continue;
            for(var v:face.vertices()){
                var a=joints[v.a()];point.set(v.ax(),v.ay(),v.az()).mul(a.scale).rotate(a.rotation).add(a.pivot);
                normal.set(face.nx(),face.ny(),face.nz()).rotate(a.rotation);
                if(v.b()!=v.a()){
                    var b=joints[v.b()];
                    blend.set(v.bx(),v.by(),v.bz());
                    float weight = v.weight();
                    if (v.shoulder() && freedom < 1) {
                        float armPixelY = -16 * v.ay();
                        float lowSocket = Math.copySign(mask == 0 ? .236f : .253f, v.bx());
                        float lowHeight = .392f - (armPixelY - .5f) / 16f;
                        blend.x = org.joml.Math.lerp(lowSocket, blend.x, freedom);
                        blend.y = org.joml.Math.lerp(lowHeight, blend.y, freedom);
                        weight *= org.joml.Math.lerp(Math.clamp(armPixelY + .5f, 0, 1), 1, freedom);
                    }
                    blend.mul(b.scale).rotate(b.rotation).add(b.pivot);
                    point.lerp(blend,weight);n2.set(face.nx(),face.ny(),face.nz()).rotate(b.rotation);
                    normal.lerp(n2,weight).normalize();
                }
                float u=v.u(),texV=v.v();
                if(material){
                    // Bias only enough to avoid coplanar flicker. Offsetting each face by a whole
                    // clothing layer separates the formerly shared corners at a joint.
                    point.fma(.00025f,normal);
                    u=ImprintSkinMesh.pigmentU(mask,u);texV=ImprintSkinMesh.pigmentV(mask,texV);
                }
                consumer.addVertex(pose,point.x,point.y,point.z).setColor(color).setUv(u,texV)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,normal.x,normal.y,normal.z);
            }
        }
    }
}
