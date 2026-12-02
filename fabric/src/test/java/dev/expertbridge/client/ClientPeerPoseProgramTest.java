package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.avatar.model.BoneTransform;import java.util.*;
import dev.expertbridge.avatar.peer.CarryPose;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class ClientPeerPoseProgramTest {
 @Test void appliesBoundedOwnerExpressionsWithoutMutatingInput(){
  var base=new BoneTransform();base.rx=3;var p=new PeerPoseProgram(List.of(PeerPoseProgram.Signal.SPEED_NORMALIZED),List.of(new PeerPoseProgram.Output("bone.head.rx",new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0),WorldVisuals.Term.constant(20),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY))))));
  var result=ClientPeerPoseProgram.apply(Map.of("head",base),p,new AvatarConstraints.State(0,0,0,.5f,new AvatarConstraints.Point(0,0,0)));
  assertEquals(10,result.get("head").rx);assertEquals(3,base.rx);assertNotSame(base,result.get("head"));
 }
 @Test void blendsEachChannelAgainstItsOriginalValueWithoutModifyingTheBase(){
  var base=new BoneTransform();base.rx=20;base.ry=-12;base.height=3;
  var p=new PeerPoseProgram(List.of(PeerPoseProgram.Signal.SPEED_NORMALIZED),List.of(
   new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(-20),new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0)))),
   new PeerPoseProgram.Output("bone.head.ry",WorldVisuals.Expr.constant(20),WorldVisuals.Expr.constant(0)),
   new PeerPoseProgram.Output("bone.head.height",WorldVisuals.Expr.constant(7),WorldVisuals.Expr.constant(1))));
  var state=new AvatarConstraints.State(0,0,0,.25f,new AvatarConstraints.Point(0,0,0));var result=ClientPeerPoseProgram.apply(Map.of("head",base),p,state);
  assertEquals(10,result.get("head").rx);assertEquals(-12,result.get("head").ry);assertEquals(7,result.get("head").height);assertEquals(20,base.rx);assertEquals(3,base.height);
 }
 @Test void genericSharedBlendReproducesLegacyStaticPoseForBoundedInputs(){
  // Comparison fixture only: authored values belong to the consumer, not Bridge runtime.
  Map<String,float[]> values=new LinkedHashMap<>();values.put("root",new float[]{-55,0,0});values.put("body",new float[]{-5,0,0});values.put("chest",new float[]{0,0,0});values.put("head",new float[]{8,-35,8});
  values.put("right_leg",new float[]{-69,-4,-3});values.put("left_leg",new float[]{-69,4,3});values.put("right_shin",new float[]{100,0,0});values.put("left_shin",new float[]{100,0,0});
  values.put("right_arm",new float[]{12,-37,71});values.put("left_arm",new float[]{-12,31,20});values.put("right_forearm",new float[]{-81,0,0});values.put("left_forearm",new float[]{-17,0,0});
  var outputs=new ArrayList<PeerPoseProgram.Output>();var base=new HashMap<String,BoneTransform>();
  values.forEach((bone,angles)->{var initial=new BoneTransform();initial.rx=bone.contains("forearm")?-15:bone.contains("shin")?15:5;initial.ry=3;initial.rz=-2;base.put(bone,initial);for(int i=0;i<3;i++)outputs.add(new PeerPoseProgram.Output("bone."+bone+"."+new String[]{"rx","ry","rz"}[i],WorldVisuals.Expr.constant(angles[i])));});
  assertEquals(36,outputs.size());
  for(float weight:new float[]{0,.1f,.5f,.9f,1}){var program=new PeerPoseProgram(List.of(),outputs,WorldVisuals.Expr.constant(weight));var actual=ClientPeerPoseProgram.apply(base,program,new AvatarConstraints.State(0,0,0,0,new AvatarConstraints.Point(0,0,0)));var expected=CarryPose.apply(base,weight);
   for(String bone:values.keySet()){var a=actual.get(bone);var e=expected.get(bone);assertEquals(e.rx,a.rx,1e-4,bone+" rx");assertEquals(e.ry,a.ry,1e-4,bone+" ry");assertEquals(e.rz,a.rz,1e-4,bone+" rz");}
  }
 }
}
