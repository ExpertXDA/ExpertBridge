package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.PeerPoseExpressions;
import java.util.*;
import dev.expertbridge.avatar.model.BoneTransform;

/** Generic bounded scalar channel application; program meaning is supplied by its owner. */
final class ClientPeerPoseProgram {
 private ClientPeerPoseProgram(){}
 private static float blend(float base,float value,float weight){return weight==0?base:weight==1?value:base+(value-base)*weight;}
 static Map<String,BoneTransform> applyAdvanced(Map<String,BoneTransform> base,PeerPoseProgram.Advanced program,boolean first,boolean slim,AvatarConstraints.State state){
  var pose=apply(base,first?program.first():program.second(),state);
  for(var goal:first?program.firstGoals():program.secondGoals())pose=ClientPeerArmGoal.apply(pose,slim,goal,state.elapsed());
  return pose;
 }
 static Map<String,BoneTransform> apply(Map<String,BoneTransform> base,PeerPoseProgram program,AvatarConstraints.State state){
  var pose=new HashMap<String,BoneTransform>();base.forEach((k,v)->pose.put(k,v.copy()));
  PeerPoseExpressions.evaluateBlended(program,state).forEach((target,value)->{
   String[] path=target.split("\\.");BoneTransform bone=pose.computeIfAbsent(path[1],key->new BoneTransform());float f=(float)value.value(),w=(float)value.weight();
   switch(path[2]){case "rx"->bone.rx=blend(bone.rx,f,w);case "ry"->bone.ry=blend(bone.ry,f,w);case "rz"->bone.rz=blend(bone.rz,f,w);case "shiftX"->bone.shiftX=blend(bone.shiftX,f,w);case "height"->bone.height=blend(bone.height,f,w);case "shiftZ"->bone.shiftZ=blend(bone.shiftZ,f,w);default->throw new IllegalArgumentException("Pose output channel");}
  });return pose;
 }
}
