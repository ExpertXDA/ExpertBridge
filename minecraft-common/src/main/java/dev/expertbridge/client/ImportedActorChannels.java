package dev.expertbridge.client;

import java.util.*;
import dev.expertbridge.avatar.expression.FacialPose;

/** Immutable interpretation of already evaluated Bridge scalar channels.
 * Source: LovsPlayer 1.5.0 AvatarRig.prepare / NpcAnimation.sampleFace / NpcEquipment.
 * No sampler, clock, entity reference or model writer. Authored equipment is data only:
 * the original ordinary-player renderer does not consume NpcAnimation.sampleItems. */
public final class ImportedActorChannels {
 private ImportedActorChannels() {}
 public record FaceDefaults(boolean enabled,float open,float smile,float brow,float squint,float expressionLink) {}
 public record HeadAim(boolean enabled,float yawDegrees,float pitchDegrees) {}
 public record Face(boolean active,float left,float right,float gazeX,float gazeY,
                    boolean facialKey,boolean manualMouth,FacialPose expression,HeadAim headAim) {}
 public record ItemPose(String attachment,boolean hidden,float rx,float ry,float rz,float ox,float oy,float oz,float scale) {}
 public record Equipment(boolean authored,Map<String,String> identifiers,Map<String,ItemPose> poses) {
  public Equipment { identifiers=Map.copyOf(identifiers);poses=Map.copyOf(poses); }
 }
 public record RootMotion(double x,double y,double z,float yaw,float groundOffset,boolean leadPlayer) {}
 public record Frame(Face face,Equipment equipment,RootMotion rootMotion) {}
 /** joinWeight is the source Clip.smooth(joinTime/12) for joining initiator, otherwise1.
  * It is computed by the existing scene runtime. During transitions authored face keys
  * are ignored, exactly as AvatarRig.prepare; rest expression can still be present. */
 public static Frame decode(Map<String,Double> values,Map<String,List<String>> dictionaries,
                            FaceDefaults defaults,boolean authoredScene,boolean transition,float joinWeight) {
  Objects.requireNonNull(defaults);Objects.requireNonNull(values);Objects.requireNonNull(dictionaries);
  for(var e:values.entrySet())if(e.getValue()==null||!Double.isFinite(e.getValue()))throw new IllegalArgumentException("Nonfinite authored channel: "+e.getKey());
  boolean active=authoredScene&&!transition&&flag(values,"face.active",values.containsKey("face.headYaw"));
  boolean expressionKey=active&&flag(values,"face.facialKey",false),manual=active&&flag(values,"face.manualMouth",false);
  FacialPose expression=defaults.enabled?new FacialPose(defaults.open,1,defaults.smile,defaults.brow,defaults.squint):null;
  if(expression!=null&&expressionKey){
   expression=expression.expression(value(values,"face.smile",0,-1,1),value(values,"face.brow",0,-1,1),value(values,"face.squint",0,0,1));
   if(manual)expression=new FacialPose(value(values,"face.open",0,0,1),1,expression.smile(),expression.brow(),expression.squint());
  }
  if(expression!=null)expression=expression.expression(expression.smile(),expression.brow(),Math.max(expression.squint(),Math.max(0,expression.smile())*defaults.expressionLink*.24f));
  boolean aim=active&&flag(values,"face.aimHead",false);float weight=finite(joinWeight,0,1);
  HeadAim head=new HeadAim(aim,value(values,"face.headYaw",0,-90,90)*weight,value(values,"face.headPitch",0,-90,90)*weight);
  Face face=new Face(active,value(values,"face.left",0,0,1),value(values,"face.right",0,0,1),value(values,"face.x",0,-1,1),value(values,"face.y",0,-1,1),expressionKey,manual,expression,head);
  Map<String,String> ids=new LinkedHashMap<>();Map<String,ItemPose> poses=new LinkedHashMap<>();boolean authored=values.keySet().stream().anyMatch(k->k.startsWith("item."));
  if(authored)for(String slot:List.of("main","off","head","helmet","chest","legs","boots")){
   String prefix="item."+slot+".";ids.put(slot,symbol(values,dictionaries,prefix+"id"));
   if(Set.of("main","off","head").contains(slot))poses.put(slot,new ItemPose(symbol(values,dictionaries,prefix+"attachment"),flag(values,prefix+"hidden",false),raw(values,prefix+"rx",0),raw(values,prefix+"ry",0),raw(values,prefix+"rz",0),raw(values,prefix+"ox",0),raw(values,prefix+"oy",0),raw(values,prefix+"oz",0),raw(values,prefix+"scale",1)));
  }
  RootMotion root=new RootMotion(values.getOrDefault("root-motion.x",0D),values.getOrDefault("root-motion.y",0D),values.getOrDefault("root-motion.z",0D),raw(values,"root-motion.yaw",0),value(values,"root-motion.groundOffset",0,0,20),flag(values,"root-motion.leadPlayer",false));
  return new Frame(face,new Equipment(authored,ids,poses),root);
 }
 private static String symbol(Map<String,Double> values,Map<String,List<String>> dict,String name){
  if(!values.containsKey(name))throw new IllegalArgumentException("Missing authored symbol channel "+name);
  double raw=values.get(name);if(raw!=Math.rint(raw))throw new IllegalArgumentException("Blended discrete symbol "+name);
  var symbols=dict.get(name);int index=(int)raw;
  if(symbols==null||index<0||index>=symbols.size())throw new IllegalArgumentException("Missing authored symbol dictionary "+name);
  return Objects.requireNonNull(symbols.get(index));
 }
 private static float raw(Map<String,Double> m,String key,float fallback){return m.containsKey(key)?m.get(key).floatValue():fallback;}
 private static float value(Map<String,Double> m,String key,float fallback,float min,float max){return finite(raw(m,key,fallback),min,max);}
 private static float finite(float v,float min,float max){return Float.isFinite(v)?Math.max(min,Math.min(max,v)):min;}
 private static boolean flag(Map<String,Double> m,String key,boolean fallback){return m.containsKey(key)?m.get(key)>=.5:fallback;}
}
