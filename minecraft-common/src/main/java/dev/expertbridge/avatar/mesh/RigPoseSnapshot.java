package dev.expertbridge.avatar.mesh;
import java.util.*;
import org.joml.*;
import dev.expertbridge.avatar.model.NpcBone;
/** Immutable copied bone values. Shared by renderer/camera/picking after final reaction assembly. */
public final class RigPoseSnapshot {
 public record Bone(float x,float y,float z,float pitch,float yaw,float roll,float sx,float sy,float sz) {
  Bone(BonePose p){this(p.pivotX,p.pivotY,p.pivotZ,p.pitch,p.yaw,p.roll,p.xScale,p.yScale,p.zScale);}
  public BonePose mutableCopy(){BonePose p=new BonePose();p.pivotX=x;p.pivotY=y;p.pivotZ=z;p.pitch=pitch;p.yaw=yaw;p.roll=roll;p.xScale=sx;p.yScale=sy;p.zScale=sz;return p;}
 }
 private final Map<NpcBone,Bone> bones;
 public static RigPoseSnapshot copyOf(Map<String,BonePose> source){return new RigPoseSnapshot(source);}
 RigPoseSnapshot(Map<String,BonePose> source){EnumMap<NpcBone,Bone> copy=new EnumMap<>(NpcBone.class);for(NpcBone b:NpcBone.values())copy.put(b,new Bone(source.get(b.id)));bones=Collections.unmodifiableMap(copy);}
 public Map<NpcBone,Bone> bones(){return bones;}
 /** Same configured chest chain and shoulder pivot, with authored upper-arm rotation neutralized.
  * Original compatibility profile uses its default shape/root pivot; no live probe or pose mutation. */
 public MeshFrame neutralShoulder(boolean left){
  Bone arm=bones.get(left?NpcBone.LEFT_ARM:NpcBone.RIGHT_ARM);
  Matrix4f m=new Matrix4f(frame(NpcBone.CHEST).getPositionMatrix()).translate(arm.x/16,arm.y/16,arm.z/16).scale(arm.sx,arm.sy,arm.sz);
  return new MeshFrame(m,new Matrix3f(m).invert().transpose());
 }
 public MeshFrame frame(NpcBone target){
  Matrix4f m=new Matrix4f();
  for(NpcBone b:RigPoseAssembler.chainTo(target)){Bone p=bones.get(b);m.translate(p.x/16,p.y/16,p.z/16).rotateZYX(p.roll,p.yaw,p.pitch).scale(p.sx,p.sy,p.sz);}
  return new MeshFrame(m,new Matrix3f(m).invert().transpose());
 }
}
