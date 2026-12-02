package dev.expertbridge.client;
import dev.expertbridge.api.CameraConstraints;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.NpcBone;

/** Generic collision constraints, driven exclusively by the shared evaluated avatar frame. */
public final class ClientCameraConstraints {
 public static Vec3 apply(Entity actor,Vec3 eye,CameraConstraints c,float partial){
  var root=ClientAvatarRuntime.root(actor.getUUID());if(root==null)return null;
  var channels=ClientAvatarRuntime.channels(actor.getUUID());Double weight=channels.get(c.weightChannel());if(weight==null||!Double.isFinite(weight)||weight<0||weight>1)return null;
  double yaw=Math.toRadians(root.yaw()),x=c.offsetX()*weight,z=c.offsetZ()*weight;
  Vec3 offset=new Vec3(x*Math.cos(yaw)-z*Math.sin(yaw),c.offsetY()*weight,z*Math.cos(yaw)+x*Math.sin(yaw));
  var hit=actor.level().clip(new ClipContext(eye,eye.add(offset),ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,actor));
  if(hit.getType()!=HitResult.Type.MISS)offset=offset.normalize().scale(Math.max(0,eye.distanceTo(hit.getLocation())-c.rayMargin()));
  eye=eye.add(offset);if(c.partner()==null)return eye;
  Entity other=null;for(Entity e:Minecraft.getInstance().level.entitiesForRendering())if(e.getUUID().equals(c.partner())){other=e;break;}
  if(other==null)return null;NativeBones.get(other,c.partnerBone(),partial);
  var frame=ClientAvatarRuntime.frame(other.getUUID());var peer=ClientAvatarRuntime.root(other.getUUID());if(frame==null||peer==null)return null;
  NpcBone bone=switch(c.partnerBone()){case ROOT->NpcBone.ROOT;case BODY_ROOT,BODY_CENTER->NpcBone.BODY;case TORSO->NpcBone.CHEST;case HEAD->NpcBone.HEAD;case RIGHT_ARM->NpcBone.RIGHT_ARM;case LEFT_ARM->NpcBone.LEFT_ARM;case RIGHT_LEG->NpcBone.RIGHT_LEG;case LEFT_LEG->NpcBone.LEFT_LEG;default->null;};
  if(bone==null)return null;
  Matrix4f matrix=new Matrix4f().rotateY((180-peer.yaw())*(float)(Math.PI/180)).scale(-peer.scale(),-peer.scale(),peer.scale()).translate(0,-1.501F,0).mul(frame.body().pose().frame(bone).getPositionMatrix());
  Vec3 origin=new Vec3(peer.worldX(),peer.worldY(),peer.worldZ());Vec3 relative=eye.subtract(origin);
  Vector3f safe=CameraBoxClearance.outside(new Vector3f((float)relative.x,(float)relative.y,(float)relative.z),matrix,new Vector3f(c.centerX(),c.centerY(),c.centerZ()),new Vector3f(c.halfX(),c.halfY(),c.halfZ()),c.margin(),c.maximum());
  Vec3 next=origin.add(safe.x,safe.y,safe.z);hit=actor.level().clip(new ClipContext(eye,next,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,actor));
  return hit.getType()==HitResult.Type.MISS?next:eye;
 }
 private ClientCameraConstraints(){}
}
