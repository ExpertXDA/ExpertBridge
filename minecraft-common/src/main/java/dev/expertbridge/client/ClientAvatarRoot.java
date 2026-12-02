package dev.expertbridge.client;
import java.util.*;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.api.AvatarRigSchema;
/** Pure source transition world projection, using the same already evaluated scalar snapshot. */
public final class ClientAvatarRoot {
 private ClientAvatarRoot(){}
 public record Root(double worldX,double worldY,double worldZ,float yaw,float scale){}
 public static Root resolve(Map<String,Double> channels){
  if(!channels.containsKey("transition.worldX"))return null;
  var bones=new HashMap<String,BoneTransform>();
  channels.forEach((key,value)->{AvatarRigSchema.validateValue(key,value);if(!key.startsWith("bone."))return;String[] p=key.split("\\.");BoneTransform b=bones.computeIfAbsent(p[1],ignored->new BoneTransform());float v=value.floatValue();switch(p[2]){case "rx"->b.rx=v;case "ry"->b.ry=v;case "rz"->b.rz=v;case "shiftX"->b.shiftX=v;case "height"->b.height=v;case "shiftZ"->b.shiftZ=v;default->throw new IllegalArgumentException(key);}});
  return resolve(channels,bones);
 }
 public static Root resolve(Map<String,Double> channels,Map<String,BoneTransform> bones){
  if(!channels.containsKey("transition.worldX"))return null;
  channels.forEach(AvatarRigSchema::validateValue);
  float scale=(float)required(channels,"transition.scale");if(scale<.05f||scale>16)throw new IllegalArgumentException("Transition scale");
  double y=required(channels,"transition.grounding")==1?required(channels,"transition.groundY")-ImportedTransitionGrounding.scaledFloor(bones,scale):required(channels,"transition.worldY");
  Root root=new Root(required(channels,"transition.worldX"),y,required(channels,"transition.worldZ"),(float)required(channels,"transition.yaw"),scale);validate(root);return root;
 }
 public static Root resolve(Map<String,Double> channels,dev.expertbridge.api.Avatars.Placement placement){
  return resolve(channels,ordinaryBones(channels),placement);
 }
 public static Root resolve(Map<String,Double> channels,Map<String,BoneTransform> bones,dev.expertbridge.api.Avatars.Placement placement){
  if(placement.relativeToActor())throw new IllegalArgumentException("Entity relative placement requires authoritative render position");
  Root transition=resolve(channels,bones);if(transition!=null)return transition;
  Objects.requireNonNull(placement,"Avatar placement");
  double x=channels.getOrDefault("root-motion.x",0D),y=channels.getOrDefault("root-motion.y",0D),z=channels.getOrDefault("root-motion.z",0D),angle=Math.toRadians(placement.heading());
  return new Root(placement.x()+x*Math.cos(angle)-z*Math.sin(angle),placement.y()+y,placement.z()+z*Math.cos(angle)+x*Math.sin(angle),placement.heading()+channels.getOrDefault("root-motion.yaw",0D).floatValue(),placement.scale());
 }
 public static Root resolve(Map<String,Double> channels,dev.expertbridge.api.Avatars.Placement placement,double actorX,double actorY,double actorZ){
  return resolve(channels,ordinaryBones(channels),placement,actorX,actorY,actorZ);
 }
 public static Root resolve(Map<String,Double> channels,Map<String,BoneTransform> bones,dev.expertbridge.api.Avatars.Placement placement,double actorX,double actorY,double actorZ){
  if(!Double.isFinite(actorX+actorY+actorZ))throw new IllegalArgumentException("Entity render position");
  if(!placement.relativeToActor())return resolve(channels,bones,placement);
  if(channels.containsKey("transition.worldX"))throw new IllegalArgumentException("Absolute transition cannot use entity-relative placement");
  return resolve(channels,bones,new dev.expertbridge.api.Avatars.Placement(placement.dimension(),actorX+placement.x(),actorY+placement.y(),actorZ+placement.z(),placement.heading(),placement.scale()));
 }
 private static Map<String,BoneTransform> ordinaryBones(Map<String,Double> channels){
  var bones=new HashMap<String,BoneTransform>();channels.forEach((key,value)->{AvatarRigSchema.validateValue(key,value);if(!key.startsWith("bone."))return;String[] p=key.split("\\.");BoneTransform b=bones.computeIfAbsent(p[1],ignored->new BoneTransform());float v=value.floatValue();switch(p[2]){case "rx"->b.rx=v;case "ry"->b.ry=v;case "rz"->b.rz=v;case "shiftX"->b.shiftX=v;case "height"->b.height=v;case "shiftZ"->b.shiftZ=v;default->throw new IllegalArgumentException(key);}});return bones;
 }
 public static void validate(Root root){if(!Double.isFinite(root.worldX())||!Double.isFinite(root.worldY())||!Double.isFinite(root.worldZ())||!Float.isFinite(root.yaw())||!Float.isFinite(root.scale()))throw new IllegalArgumentException("Source-nonfinite avatar world projection");}
 private static double required(Map<String,Double> channels,String key){Double value=channels.get(key);if(value==null||!Double.isFinite(value))throw new IllegalArgumentException("Missing transition channel: "+key);return value;}
}
