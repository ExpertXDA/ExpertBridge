package dev.expertbridge.client;

import dev.expertbridge.api.PeerPoseProgram;
import dev.expertbridge.avatar.contact.SceneTouchArm;
import dev.expertbridge.avatar.peer.PeerKinematics;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.BoneTransform;

/** Actor-local reach operation with all target and timing values supplied by the program owner. */
final class ClientPeerArmGoal {
 private ClientPeerArmGoal(){}
 static Map<String,BoneTransform> apply(Map<String,BoneTransform> base,boolean slim,PeerPoseProgram.ArmGoal goal,double elapsed){
  Objects.requireNonNull(base);Objects.requireNonNull(goal);if(!Double.isFinite(elapsed)||elapsed<0)throw new IllegalArgumentException("Arm goal time");
  var ref=goal.reference();boolean left=ref.side()==PeerPoseProgram.Side.LEFT;var arm=new SceneTouchArm(left);var pose=ClientPeerArmLink.reference(base,ref);
  arm.begin(pose,0,0,0,0,slim,0,PeerKinematics.shoulder(pose,slim,left));int keep=goal.preserveAxes();
  var target=new Vector3f((keep&PeerPoseProgram.ArmGoal.KEEP_X)!=0?arm.palm.x:goal.x(),(keep&PeerPoseProgram.ArmGoal.KEEP_Y)!=0?arm.palm.y:goal.y(),(keep&PeerPoseProgram.ArmGoal.KEEP_Z)!=0?arm.palm.z:goal.z());
  arm.solve(target,180,1);float t=(float)Math.max(0,Math.min(1,elapsed/goal.fadeTicks()));float weight=t*t*(3-2*t);
  String upper=left?"left_arm":"right_arm",lower=left?"left_forearm":"right_forearm";var out=new HashMap<>(base);
  var result=arm.blend(base.getOrDefault(upper,new BoneTransform()),base.getOrDefault(lower,new BoneTransform()),weight);
  out.put(upper,result.get(upper).copy());out.put(lower,result.get(lower).copy());return out;
 }
}
