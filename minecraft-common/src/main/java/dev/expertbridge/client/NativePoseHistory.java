package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.*;
import dev.expertbridge.api.Visuals.Bone;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.phys.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Opt-in echoes of the player that was actually evaluated by the native model renderer. */
final class NativePoseHistory {
    private NativePoseHistory() {}
    private static final Bone[] BONES={Bone.HEAD,Bone.TORSO,Bone.RIGHT_ARM,Bone.LEFT_ARM,Bone.RIGHT_LEG,Bone.LEFT_LEG};
    private static final PlayerModelPart[] WEAR={PlayerModelPart.HAT,PlayerModelPart.JACKET,PlayerModelPart.RIGHT_SLEEVE,
            PlayerModelPart.LEFT_SLEEVE,PlayerModelPart.RIGHT_PANTS_LEG,PlayerModelPart.LEFT_PANTS_LEG};
    private record Key(UUID id,boolean hands){}
    private record Sample(long tick,NativeBones.Frame[] bones, PlayerSkin skin,int layers, Vec3 origin){}
    private record Echo(Sample old,Sample current,float mix,float alpha){}
    private record Draw(Vec3 origin,boolean hands,List<Echo> echoes){}
    private static final class Track {
        final Deque<Sample> rows=new ArrayDeque<>();
        String mode="";
        double changed;
        Ghost node;
    }
    private static final class Ghost extends Display.ItemDisplay {
        Draw frame;
        Ghost(ClientLevel world){super(EntityType.ITEM_DISPLAY,world); noPhysics=true;setNoGravity(true);}
        @Override public boolean isPickable(){return false;}
        @Override public boolean canBeHitByProjectile(){return false;}
        @Override public AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(5);}
    }
    private static final Map<Key,Track> tracks=new HashMap<>();
    private static final Set<Key> seen=new HashSet<>();
    private static final Map<DisplayEntityRenderState,Draw> rendering=new WeakHashMap<>();

    private static long rendered;
    static long rendered(){return rendered;}
    static int actors(){return tracks.size();}
    static void clear(){rendered=0;for(var t:tracks.values())remove(t); tracks.clear();seen.clear();rendering.clear();}
    static void begin(){seen.clear();}
    static void end(){tracks.entrySet().removeIf(e->{if(seen.contains(e.getKey()))return false; remove(e.getValue());return true;});}
    private static void remove(Track t){if(t.node!=null)t.node.discard();t.rows.clear();}
    static boolean marker(String key) {
        return switch(key){case "history_hands","history_hands_merge","history_body","history_body_stop","history_body_merge" -> true; default -> false;};
    }

    static void update(Entity target,String name,float partial,boolean first,java.util.function.IntSupplier nextId) {
        var mc=Minecraft.getInstance();
        boolean hands=name.startsWith("history_hands");
        if(!(target instanceof AbstractClientPlayer player) || player.isRemoved() || mc.player==null || mc.level==null
                || player!=mc.player && player.isInvisibleTo(mc.player)) return;
        Key key=new Key(player.getUUID(),hands);
        if(!seen.add(key) || (tracks.size()>=32 && !tracks.containsKey(key)))return;
        long tick=player.level().getGameTime();double now=tick+partial;
        Track t=tracks.computeIfAbsent(key,k->new Track());
        if(!name.equals(t.mode)){t.mode=name;t.changed=now;}
        boolean stop=name.endsWith("_stop"), merge=name.endsWith("_merge");
        Sample last=t.rows.peekLast();
        Sample current=!merge && last!=null && last.tick==tick?last:capture(player,hands,tick,partial);
        if(current==null){remove(t);tracks.remove(key);return;}
        if(last!=null && (last.origin.distanceToSqr(current.origin)>9 || !stop&&tick-last.tick>14))t.rows.clear();
        if(!stop && (t.rows.isEmpty() || t.rows.getLast().tick!=tick)){
            t.rows.add(current);while(t.rows.size()>12)t.rows.removeFirst();
        }
        var echoes=new ArrayList<Echo>(2);
        for(int i=1;i<=2;i++){
            double phase=now-t.changed;
            float blend=merge?ease((float)(phase/6)):0;
            float opacity=(i==1?.30f:.18f)*(stop?1-ease((float)((phase-(2-i)*3)/4)):1);
            if(opacity<=.015f || merge && blend>=.999f&&i==2)continue;
            long seek=(long)(stop?t.changed:now)-i*3;
            Sample old=null;
            for(var row:t.rows){if(row.tick>seek)break;old=row;}
            if(old==null)continue;
            // A past full body may be seen by turning back. Keep any shell crossing the actual
            // first-person camera out of that view, including the merged, current-time copy.
            if(first && !hands && old.bones[0].position().lerp(current.bones[0].position(),blend)
                    .distanceToSqr(mc.gameRenderer.getMainCamera().position())<.6*.6)continue;
            echoes.add(new Echo(old,current,blend,opacity));
        }
        if(echoes.isEmpty()){if(t.node!=null){t.node.discard();t.node=null;}return;}
        if(t.node==null || t.node.isRemoved()){
            t.node=new Ghost(mc.level);t.node.setId(nextId.getAsInt());t.node.setUUID(UUID.randomUUID());
            t.node.setPos(current.origin);t.node.setOldPosAndRot();mc.level.addEntity(t.node);
        }
        t.node.setPos(current.origin);t.node.setOldPosAndRot();t.node.frame=new Draw(current.origin,hands,List.copyOf(echoes));
    }
    private static float ease(float p){float t=Math.clamp(p,0,1);return t*t*(3-2*t);}
    private static Sample capture(AbstractClientPlayer p,boolean hands,long tick,float partial){
        var bones=new NativeBones.Frame[BONES.length];int bits=0;
        for(int i=0;i<BONES.length;i++){
            if(hands && i!=2 && i!=3)continue;
            var bone=NativeBones.get(p,BONES[i],partial);if(bone==null)return null;
            bones[i]=new NativeBones.Frame(bone.position(),new Quaternionf(bone.rotation()),new Vector3f(bone.scale()));
            if(p.isModelPartShown(WEAR[i]))bits|=1<<i;
        }
        return new Sample(tick,bones,p.getSkin(),bits,p.getPosition(partial));
    }
    static void extract(Display.ItemDisplay entity,ItemDisplayEntityRenderState state){
        if(entity instanceof Ghost g&&g.frame!=null)rendering.put(state,g.frame);else rendering.remove(state);
    }
    private record Face(int bone,boolean outer,List<ModelPart.Vertex> points,Vector3f normal){}
    private static EntityModelSet owner;
    private static final List<List<Face>> geometry=new ArrayList<>();
    private static List<Face> bake(EntityModelSet models,boolean slim,boolean hands){
        var m=new PlayerModel(models.bakeLayer(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER),slim);
        ModelPart[] base={m.head,m.body,m.rightArm,m.leftArm,m.rightLeg,m.leftLeg};
        ModelPart[] wear={m.hat,m.jacket,m.rightSleeve,m.leftSleeve,m.rightPants,m.leftPants};
        var faces=new ArrayList<Face>();
        for(int i=0;i<BONES.length;i++){
            if(hands&&i!=2&&i!=3)continue;
            final int joint=i;
            for(boolean outer:new boolean[]{false,true}){
                ModelPart part=(outer?wear:base)[i];
                part.visit(new PoseStack(),(pose,path,index,cube)->{
                    if(!path.isEmpty())return;
                    for(var poly:cube.polygons){
                        var raw=List.of(poly.vertices());
                        var points=hands?belowWrist(raw):raw;
                        if(points.size()==4)faces.add(new Face(joint,outer,points,new Vector3f(poly.normal())));
                    }
                });
            }
        }
        return List.copyOf(faces);
    }
    static List<ModelPart.Vertex> belowWrist(List<ModelPart.Vertex> raw){
        var out=new ArrayList<ModelPart.Vertex>(4);var prev=raw.getLast();
        for(var next:raw){
            if((prev.y()>6.5f)!=(next.y()>6.5f)){
                float t=(6.5f-prev.y())/(next.y()-prev.y());
                out.add(new ModelPart.Vertex(mix(prev.x(),next.x(),t),6.5f,mix(prev.z(),next.z(),t),
                        mix(prev.u(),next.u(),t),mix(prev.v(),next.v(),t)));
            }
            if(next.y()>6.5f)out.add(next);prev=next;
        }
        return out;
    }
    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    static boolean submit(DisplayEntityRenderState entity,PoseStack stack,SubmitNodeCollector collector){
        Draw draw=rendering.get(entity);if(draw==null)return false; rendered+=draw.echoes.size();
        var models=Minecraft.getInstance().getEntityModels();
        if(owner!=models){
            owner=models;geometry.clear();
            for(boolean slim:new boolean[]{false,true})for(boolean hands:new boolean[]{false,true})geometry.add(bake(models,slim,hands));
        }
        for(var e:draw.echoes){
            var skin=e.old.skin;
            var faces=geometry.get((skin.model()==PlayerModelType.SLIM?2:0)+(draw.hands?1:0));
            var type=RenderTypes.entityTranslucent(skin.body().texturePath());
            collector.submitCustomGeometry(stack,type,(pose,vc)->draw(draw,e,faces,pose,vc));
        }
        return true;
    }
    private static void draw(Draw draw,Echo e,List<Face> faces,PoseStack.Pose pose,VertexConsumer vc){
        int color=((int)(255*e.alpha)<<24)|0xEDD194;
        var temp=new Vector3f();
        for(var face:faces){
            if(face.outer && (e.old.layers&(1<<face.bone))==0)continue;
            var a=e.old.bones[face.bone];var b=e.current.bones[face.bone];
            var pivot=a.position().lerp(b.position(),e.mix).subtract(draw.origin);
            var rotation=new Quaternionf(a.rotation()).slerp(b.rotation(),e.mix);
            var scale=new Vector3f(a.scale()).lerp(b.scale(),e.mix);
            var normal=new Vector3f(-face.normal.x,-face.normal.y,face.normal.z).rotate(rotation);
            for(var v:face.points){
                temp.set(-v.x()/16,-v.y()/16,v.z()/16).mul(scale).rotate(rotation);
                vc.addVertex(pose,(float)pivot.x+temp.x,(float)pivot.y+temp.y,(float)pivot.z+temp.z)
                    .setColor(color).setUv(v.u(),v.v()).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT).setNormal(pose,normal.x,normal.y,normal.z);
            }
        }
    }
}
