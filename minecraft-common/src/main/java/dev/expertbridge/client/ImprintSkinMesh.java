package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.player.PlayerModel;

/** The actual baked vanilla player UVs, cut into connected strips at the animated elbow, wrist and knee. */
public final class ImprintSkinMesh {
    public record Vertex(int a,int b,float weight,float ax,float ay,float az,float bx,float by,float bz,float u,float v) {
        boolean shoulder() { return b == 1 && (a == 2 || a == 5); }
    }
    public record Quad(int mask,Vertex[] vertices,float nx,float ny,float nz) {}
    private final List<Quad> quads=new ArrayList<>();
    private final List<Quad> readOnlyQuads=Collections.unmodifiableList(quads);
    public List<Quad> quads(){return readOnlyQuads;}

    // The optional outer layer is a larger, already baked Minecraft cube. Its pigment uses
    // the base garment's UV island, so bare and clothed arms carry exactly the same design.
    static int wearMask(int joint) {
        if(joint==0) return 64;
        if(joint==1) return 2;
        if(joint<=4) return 8;
        if(joint<=7) return 4;
        return joint<=10?32:16;
    }
    static float pigmentU(int mask,float u) {
        return switch(mask) { case 64 -> u-.5f; case 4 -> u-.25f; case 16 -> u+.25f; default -> u; };
    }
    static float pigmentV(int mask,float v) {
        return switch(mask) { case 2,8,32 -> v-.25f; default -> v; };
    }

    static float shoulderFreedom(float neckAlignment) {
        // A deep head tilt swings the outer hat through the raised collar. Taper toward the
        // low shoulder contact as the head approaches the chest, with no switch between poses.
        float t = Math.clamp((neckAlignment - .89f) / .04f, 0, 1);
        return t * t * (3 - 2 * t);
    }
    public ImprintSkinMesh(EntityModelSet models, boolean slim) {
        var m=new PlayerModel(models.bakeLayer(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER),slim);
        single(m.head,0,0,0);single(m.hat,64,0,0);
        single(m.body,0,1,12);single(m.jacket,2,1,12);
        limb(m.rightArm,0,2,-1,4,8);limb(m.rightSleeve,8,2,-1,4,8);
        limb(m.leftArm,0,5,1,4,8);limb(m.leftSleeve,4,5,1,4,8);
        limb(m.rightLeg,0,8,0,6,10);limb(m.rightPants,32,8,0,6,10);
        limb(m.leftLeg,0,11,0,6,10);limb(m.leftPants,16,11,0,6,10);
    }
    private void single(ModelPart part,int mask,int joint,float originY) {
        geometry(part,mask,joint,0,new float[]{originY});
    }
    private void limb(ModelPart part,int mask,int joint,float distalX,float bend,float wrist) {
        geometry(part,mask,joint,distalX,new float[]{0,bend,wrist});
    }
    private void geometry(ModelPart part,int mask,int joint,float distalX,float[] pivots) {
        part.visit(new PoseStack(),(pose,path,index,cube)->{
            // Children such as the outer sleeve have their own visibility bit and are visited explicitly.
            if(!path.isEmpty())return;
            for(var polygon:cube.polygons) {
                List<ModelPart.Vertex> portion=Arrays.asList(polygon.vertices());
                if (joint == 2 || joint == 5) {
                    // Finish the shoulder blend before the elbow blend starts.
                    for (float cut : new float[]{-.5f, .5f, 1.65f, 2.65f}) {
                        add(clip(portion,cut,false),polygon,mask,joint,distalX,pivots);
                        portion=clip(portion,cut,true);
                    }
                }
                for(int k=1;k<pivots.length;k++)for(float offset:new float[]{-.7f,0,.7f}){
                    float cut=pivots[k]+offset;
                    add(clip(portion,cut,false),polygon,mask,joint,distalX,pivots);
                    portion=clip(portion,cut,true);
                }
                add(portion,polygon,mask,joint,distalX,pivots);
            }
        });
    }
    private static List<ModelPart.Vertex> clip(List<ModelPart.Vertex> source,float plane,boolean above) {
        if(source.isEmpty())return source;
        var out=new ArrayList<ModelPart.Vertex>(4);
        var last=source.getLast();boolean before=above?last.y()>plane:last.y()<=plane;
        for(var next:source) {
            boolean after=above?next.y()>plane:next.y()<=plane;
            if(before!=after) {
                float t=(plane-last.y())/(next.y()-last.y());
                out.add(new ModelPart.Vertex(mix(last.x(),next.x(),t),plane,mix(last.z(),next.z(),t),
                        mix(last.u(),next.u(),t),mix(last.v(),next.v(),t)));
            }
            if(after)out.add(next);
            last=next;before=after;
        }
        return out;
    }
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private void add(List<ModelPart.Vertex> vs,ModelPart.Polygon face,int mask,int joint,float distalX,float[] p) {
        if(vs.size()!=4)return;
        var points=new Vertex[4];
        for(int i=0;i<4;i++) {
            var v=vs.get(i);int a=0,b=0;float weight=0;
            for(int n=1;n<p.length;n++){
                if(v.y()>=p[n]+.7f){a=b=n;weight=0;}
                else if(v.y()>p[n]-.7f){a=n-1;b=n;weight=(v.y()-p[n]+.7f)/1.4f;break;}
                else break;
            }
            if ((joint == 2 || joint == 5) && a == 0 && b == 0 && v.y() < 2.65f) {
                int side = joint == 2 ? -1 : 1;
                // Weld the medial edge from the top of the shoulder through the upper sleeve.
                // Seat both layers inside the bare torso: a skin can enable the jacket layer
                // while leaving its atlas texels transparent.
                float medial = Math.clamp(-side * v.x(), 0, 1);
                float shoulderBand = Math.clamp(2.65f-v.y(),0,1);
                float blend = medial * shoulderBand;
                float shoulderX = side * .224f;
                float shoulderY = .56f - (v.y()+2.25f)/16f;
                points[i] = new Vertex(joint,1,blend,v.x()/16,-v.y()/16,-v.z()/16,
                    shoulderX,shoulderY,-v.z()*.036f,v.u(),v.v());
                continue;
            }
            points[i]=new Vertex(joint+a,joint+b,weight,(v.x()-(a==0?0:distalX))/16,(p[a]-v.y())/16,-v.z()/16,
                    (v.x()-(b==0?0:distalX))/16,(p[b]-v.y())/16,-v.z()/16,v.u(),v.v());
        }
        var n=face.normal();quads.add(new Quad(mask,points,n.x(),-n.y(),-n.z()));
    }
}
