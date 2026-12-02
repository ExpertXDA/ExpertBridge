// Reach geometry adapted from LovsPlayer 1.5.0, copyright 2026 webhm; see licenses.
package dev.expertbridge.client;

import dev.expertbridge.api.PeerPoseProgram;
import dev.expertbridge.avatar.contact.SceneTouchArm;
import dev.expertbridge.avatar.peer.PeerKinematics;
import dev.expertbridge.avatar.peer.Vec3d;
import java.util.*;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.BoneTransform;

/** Data-selected two-arm reach constraint; it owns no gameplay or timing state. */
final class ClientPeerArmLink {
 private ClientPeerArmLink(){}
 private record Rest(Vector3f shoulder,Vector3f palm){}
 private static boolean left(PeerPoseProgram.ArmReference arm){return arm.side()==PeerPoseProgram.Side.LEFT;}
 static Map<String,BoneTransform> reference(Map<String,BoneTransform> base,PeerPoseProgram.ArmReference ref){
  var pose=new HashMap<>(base);boolean left=left(ref);String upper=left?"left_arm":"right_arm",lower=left?"left_forearm":"right_forearm";
  var a=base.getOrDefault(upper,new BoneTransform()).copy();a.rx=ref.upperX();a.ry=ref.upperY();a.rz=ref.upperZ();pose.put(upper,a);
  var b=base.getOrDefault(lower,new BoneTransform()).copy();b.rx=ref.lowerX();b.ry=ref.lowerY();b.rz=ref.lowerZ();pose.put(lower,b);return pose;
 }
 private static Rest rest(Vec3d position,float yaw,boolean slim,PeerPoseProgram.ArmReference ref){
  boolean left=left(ref);var arm=new SceneTouchArm(left);var pose=reference(Map.of(),ref);
  arm.begin(pose,(float)position.x,(float)position.y,(float)position.z,yaw,slim,0,PeerKinematics.shoulder(pose,slim,left));return new Rest(new Vector3f(arm.shoulder),new Vector3f(arm.palm));
 }
 static Vector3f target(Vec3d first,float firstYaw,boolean firstSlim,Vec3d second,float secondYaw,boolean secondSlim,PeerPoseProgram.ArmLink link){
  Rest a=rest(first,firstYaw,firstSlim,link.first()),b=rest(second,secondYaw,secondSlim,link.second());Vector3f target=new Vector3f(a.palm).lerp(b.palm,.5f),axis=new Vector3f(b.shoulder).sub(a.shoulder);float distance=axis.length(),one=a.shoulder.distance(a.palm),two=b.shoulder.distance(b.palm);
  if(distance<1e-5f||distance>=one+two||distance<=Math.abs(one-two))return target;
  axis.div(distance);float along=(one*one-two*two+distance*distance)/(2*distance);Vector3f center=new Vector3f(a.shoulder).fma(along,axis),radial=new Vector3f(target).sub(center);radial.fma(-radial.dot(axis),axis);
  return radial.lengthSquared()<1e-8f?target:center.fma((float)Math.sqrt(Math.max(0,one*one-along*along))/radial.length(),radial);
 }
 static Map<String,BoneTransform> apply(Map<String,BoneTransform> base,Vec3d position,float yaw,boolean slim,PeerPoseProgram.ArmReference ref,Vector3f target,float weight){
  boolean left=left(ref);var arm=new SceneTouchArm(left);var pose=reference(base,ref);arm.begin(pose,(float)position.x,(float)position.y,(float)position.z,yaw,slim,0,PeerKinematics.shoulder(pose,slim,left));arm.solve(target,180,1);
  String upper=left?"left_arm":"right_arm",lower=left?"left_forearm":"right_forearm";var result=new HashMap<>(base);var blended=arm.blend(base.getOrDefault(upper,new BoneTransform()),base.getOrDefault(lower,new BoneTransform()),weight);result.put(upper,blended.get(upper).copy());result.put(lower,blended.get(lower).copy());return result;
 }
}
