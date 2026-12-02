package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.avatar.model.*;
import java.util.*;
/** Composes already-sampled Bridge layers. Never owns a clock or invokes an alternate sampler. */
public final class AvatarScalarAdapter {
 private AvatarScalarAdapter(){}
 public record Pose(Map<String,BoneTransform> bones,Map<String,Double> face,Map<String,Double> channels){
  public Pose{var copy=new HashMap<String,BoneTransform>();bones.forEach((k,v)->copy.put(k,v.copy()));bones=Collections.unmodifiableMap(copy);face=Map.copyOf(face);channels=Map.copyOf(channels);}
  @Override public Map<String,BoneTransform> bones(){var copy=new HashMap<String,BoneTransform>();bones.forEach((k,v)->copy.put(k,v.copy()));return Collections.unmodifiableMap(copy);}
 }
 public static Pose compose(List<ClientAnimations.Sample> samples){return compose(samples,new dev.expertbridge.core.AnimationExpressions.Budget(Animations.MAX_ACTIVE_SCALAR_OPS));}
 public static Pose compose(List<ClientAnimations.Sample> samples,dev.expertbridge.core.AnimationExpressions.Budget budget){
  var combined=new HashMap<String,Double>();var raw=new HashMap<String,Integer>();var typedTargets=new HashSet<String>();
  // Plan before folding: an earlier ordinary contributor must round in binary32 too.
  for(var sample:samples)if(weight(sample)>0)for(String target:sample.binary32().keySet())if(included(sample,target)){AvatarRigSchema.validateBinary32(target,AvatarRigSchema.unit(target));typedTargets.add(target);}
  for(var sample:samples){
   float weight=weight(sample);
   for(var entry:sample.scalars().entrySet()){
    String target=entry.getKey();double value=entry.getValue();AvatarRigSchema.unit(target);
    if(!Double.isFinite(value))throw new IllegalArgumentException("Nonfinite avatar scalar sample");
    if(!included(sample,target)||weight==0)continue;
    AvatarRigSchema.validateValue(target,value);
    if(typedTargets.contains(target)){budget.consume(Animations.BINARY32_COMPOSITION_OPS);fold(raw,target,Float.floatToRawIntBits((float)value),weight,sample.layer().blend());continue;}
    if(AvatarRigSchema.isDiscrete(target)){
     if(sample.layer().blend()==Animations.Blend.ADDITIVE)throw new IllegalArgumentException("Discrete avatar channels require override ownership");
     combined.put(target,value);continue;
    }
    double prior=combined.getOrDefault(target,target.endsWith(".scale")||target.equals("transition.entryWeight")||target.equals("face.headEntry")?1D:0D);
    double next=sample.layer().blend()==Animations.Blend.ADDITIVE?prior+value*weight:prior+(value-prior)*weight;
    AvatarRigSchema.validateValue(target,next);combined.put(target,next);
   }
   for(var entry:sample.binary32().entrySet())if(weight>0&&included(sample,entry.getKey())){
    AvatarRigSchema.validateBinary32(entry.getKey(),AvatarRigSchema.unit(entry.getKey()));
    budget.consume(Animations.BINARY32_COMPOSITION_OPS);fold(raw,entry.getKey(),entry.getValue(),weight,sample.layer().blend());
   }
  }
  var bones=new HashMap<String,BoneTransform>();var face=new HashMap<String,Double>();
  for(var e:combined.entrySet()){
   String[] p=e.getKey().split("\\.");if(p[0].equals("face")){face.put(p[1],e.getValue());continue;}
   if(p[0].equals("bone"))putBone(bones,p,e.getValue().floatValue());
  }
  raw.forEach((target,bits)->putBone(bones,target.split("\\."),Float.intBitsToFloat(bits)));
  // Raw payloads leave the transport representation here. Existing role/physics and late clamp own geometry.
  return new Pose(bones,face,combined);
 }
 private static float weight(ClientAnimations.Sample sample){if(!Float.isFinite(sample.weight()))throw new IllegalArgumentException("Nonfinite avatar layer weight");return Math.max(0,Math.min(1,sample.weight()));}
 private static boolean included(ClientAnimations.Sample sample,String target){
  String[] p=target.split("\\.");if(!p[0].equals("bone")||sample.layer().mask().isEmpty())return true;
  if(p.length!=3)throw new IllegalArgumentException("Invalid bone target");
  return sample.layer().mask().getOrDefault(p[1],Set.of()).contains(p[2].startsWith("r")?Animations.Channel.ROTATION:Animations.Channel.TRANSLATION);
 }
 private static void fold(Map<String,Integer> raw,String target,int value,float weight,Animations.Blend blend){
  int prior=raw.getOrDefault(target,0);
  int next=blend==Animations.Blend.ADDITIVE?Binary32Data.add(prior,Binary32Data.multiply(value,Float.floatToRawIntBits(weight))):weight==1?value:Binary32Data.lerp(prior,value,weight);
  raw.put(target,next);
 }
 private static void putBone(Map<String,BoneTransform> bones,String[] p,float value){
  BoneTransform b=bones.computeIfAbsent(p[1],key->new BoneTransform());
  switch(p[2]){case "rx"->b.rx=value;case "ry"->b.ry=value;case "rz"->b.rz=value;case "shiftX"->b.shiftX=value;case "height"->b.height=value;case "shiftZ"->b.shiftZ=value;default->throw new IllegalArgumentException("Unknown bone channel");}
 }
}
