package dev.expertbridge.client;

import dev.expertbridge.api.PeerPoseProgram;
import dev.expertbridge.avatar.contact.SceneTouchArm;
import dev.expertbridge.avatar.peer.CarryLift;
import dev.expertbridge.avatar.peer.CarryPose;
import dev.expertbridge.avatar.peer.PeerKinematics;
import dev.expertbridge.core.WorldCodec;
import java.util.*;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import dev.expertbridge.avatar.model.BoneTransform;
import static org.junit.jupiter.api.Assertions.*;

/** Reference fixture for migration; the generic solver receives all pose constants from its owner. */
class ClientPeerArmGoalTest {
 @Test void authoredTargetsMatchExistingLocalReachForBothModels(){
  var reference=CarryPose.playerArms();
  for(boolean slim:new boolean[]{false,true})for(boolean left:new boolean[]{false,true})for(double age:new double[]{0,1,5,9,17,18,45}){
   String upper=left?"left_arm":"right_arm",lower=left?"left_forearm":"right_forearm";
   var a=reference.get(upper);var b=reference.get(lower);
   var ref=new PeerPoseProgram.ArmReference(left?PeerPoseProgram.Side.LEFT:PeerPoseProgram.Side.RIGHT,a.rx,a.ry,a.rz,b.rx,b.ry,b.rz);
   var goal=new PeerPoseProgram.ArmGoal(ref,0,left?1.04f:.9f,left?.43f:.34f,PeerPoseProgram.ArmGoal.KEEP_X,18);
   var base=new HashMap<String,BoneTransform>();var initialArm=new BoneTransform();initialArm.rx=11;initialArm.ry=-4;var initialLower=new BoneTransform();initialLower.rx=-8;base.put(upper,initialArm);base.put(lower,initialLower);
   var expectedReference=new HashMap<>(base);expectedReference.putAll(reference);var arm=new SceneTouchArm(left);
   arm.begin(expectedReference,0,0,0,0,slim,0,PeerKinematics.shoulder(expectedReference,slim,left));arm.solve(new Vector3f(arm.palm.x,left?1.04f:.9f,left?.43f:.34f),180,1);
   var expected=arm.blend(initialArm,initialLower,CarryLift.pose(age));var actual=ClientPeerArmGoal.apply(base,slim,goal,age);
   for(String key:List.of(upper,lower)){assertEquals(expected.get(key).rx,actual.get(key).rx,1e-5,key+" rx");assertEquals(expected.get(key).ry,actual.get(key).ry,1e-5,key+" ry");assertEquals(expected.get(key).rz,actual.get(key).rz,1e-5,key+" rz");}
   assertEquals(11,base.get(upper).rx);assertEquals(-8,base.get(lower).rx);
  }
 }
 @Test void preservesReferencePalmForEveryAxis(){
  var ref=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.RIGHT,-30,10,5,-55,0,0);var base=Map.<String,BoneTransform>of();
  var a=new PeerPoseProgram.ArmGoal(ref,-7,7,-7,7,12);var b=new PeerPoseProgram.ArmGoal(ref,7,-7,7,7,12);
  var first=ClientPeerArmGoal.apply(base,false,a,12);var second=ClientPeerArmGoal.apply(base,false,b,12);
  for(String key:List.of("right_arm","right_forearm")){assertEquals(first.get(key).rx,second.get(key).rx,1e-6);assertEquals(first.get(key).ry,second.get(key).ry,1e-6);assertEquals(first.get(key).rz,second.get(key).rz,1e-6);}
 }
 @Test void validatesAndRoundTripsData(){
  var ref=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,0,0,0,-30,0,0);var goal=new PeerPoseProgram.ArmGoal(ref,1,2,3,5,18);
  assertEquals(goal,WorldCodec.decode(WorldCodec.encode(goal)));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmGoal(ref,Float.NaN,0,0,0,18));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmGoal(ref,9,0,0,0,18));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmGoal(ref,0,0,0,8,18));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmGoal(ref,0,0,0,0,0));
  assertThrows(IllegalArgumentException.class,()->ClientPeerArmGoal.apply(Map.of(),false,goal,Double.NaN));
 }
 @Test void advancedProgramAppliesGoalsOnlyToTheirAuthoredActor(){
  var ref=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.RIGHT,0,0,0,-30,0,0);var goal=new PeerPoseProgram.ArmGoal(ref,0,1,.3f,PeerPoseProgram.ArmGoal.KEEP_X,18);var empty=new PeerPoseProgram(List.of(),List.of());
  var program=new PeerPoseProgram.Advanced(empty,empty,null,List.of(goal),List.of());var state=new dev.expertbridge.api.AvatarConstraints.State(18,0,0,0,new dev.expertbridge.api.AvatarConstraints.Point(0,0,0));
  var first=ClientPeerPoseProgram.applyAdvanced(Map.of(),program,true,false,state);var second=ClientPeerPoseProgram.applyAdvanced(Map.of(),program,false,false,state);
  assertTrue(first.containsKey("right_arm"));assertTrue(first.containsKey("right_forearm"));assertTrue(second.isEmpty());
 }
}
