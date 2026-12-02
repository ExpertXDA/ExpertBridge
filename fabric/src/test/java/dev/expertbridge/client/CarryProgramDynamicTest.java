package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.avatar.peer.CarryPose;
import dev.expertbridge.avatar.peer.TogetherMath;
import dev.expertbridge.core.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import dev.expertbridge.avatar.model.BoneTransform;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expertbridge.api.WorldVisuals.*;

/** Migration comparison fixture only; the authored data must live in the consumer. */
class CarryProgramDynamicTest {
 private static Expr e(Term... terms){return new Expr(List.of(terms));}
 private static Term p(int index){return Term.parameter(index);}
 private static Term c(double value){return Term.constant(value);}
 private static Term op(Op operation){return Term.operation(operation);}
 private static PeerPoseProgram program(){
  // Inputs 0..2; derived variables phase, speed, transition and right sway are 3..6.
  var variables=List.of(
   e(p(1),c(2*Math.PI/1.45),op(Op.MULTIPLY)),
   e(p(2),c(2),op(Op.MULTIPLY),c(0),c(1),op(Op.CLAMP)),
   e(p(0),c(18),op(Op.DIVIDE),c(0),c(1),op(Op.CLAMP)),
   e(p(3),op(Op.SIN),p(4),op(Op.MULTIPLY)));
  var weight=e(p(5),p(5),op(Op.MULTIPLY),c(3),c(2),p(5),op(Op.MULTIPLY),op(Op.SUBTRACT),op(Op.MULTIPLY));
  Map<String,float[]> authored=new LinkedHashMap<>();authored.put("root",new float[]{-55,0,0});authored.put("body",new float[]{-5,0,0});authored.put("chest",new float[]{0,0,0});authored.put("head",new float[]{8,-35,8});
  authored.put("right_leg",new float[]{-69,-4,-3});authored.put("left_leg",new float[]{-69,4,3});authored.put("right_shin",new float[]{100,0,0});authored.put("left_shin",new float[]{100,0,0});authored.put("right_arm",new float[]{12,-37,71});authored.put("left_arm",new float[]{-12,31,20});authored.put("right_forearm",new float[]{-81,0,0});authored.put("left_forearm",new float[]{-17,0,0});
  var dynamic=Map.of(
   "right_leg",e(c(-69),p(6),c(1.2),op(Op.MULTIPLY),op(Op.ADD)),
   "left_leg",e(c(-69),p(3),c(.35),op(Op.ADD),op(Op.SIN),p(4),op(Op.MULTIPLY),c(1.2),op(Op.MULTIPLY),op(Op.ADD)),
   "right_shin",e(c(100),p(6),c(6),op(Op.MULTIPLY),op(Op.ADD)),
   "left_shin",e(c(100),p(3),c(1.8),op(Op.ADD),c(.25),p(3),c(.43),op(Op.MULTIPLY),op(Op.SIN),op(Op.MULTIPLY),op(Op.ADD),op(Op.SIN),c(.85),op(Op.MULTIPLY),p(4),op(Op.MULTIPLY),c(6),op(Op.MULTIPLY),op(Op.ADD)));
  var outputs=new ArrayList<PeerPoseProgram.Output>();
  authored.forEach((bone,angles)->{for(int i=0;i<3;i++)outputs.add(new PeerPoseProgram.Output("bone."+bone+"."+new String[]{"rx","ry","rz"}[i],i==0&&dynamic.containsKey(bone)?dynamic.get(bone):Expr.constant(angles[i])));});
  return new PeerPoseProgram(List.of(PeerPoseProgram.Signal.ELAPSED_TICKS,PeerPoseProgram.Signal.PATH_LENGTH_BLOCKS,PeerPoseProgram.Signal.SPEED_NORMALIZED),outputs,weight,variables);
 }
 @Test void dynamicProgramMatchesSourcePoseAcrossTransitionAndMovement(){
  var program=program();var pair=new PeerPoseProgram.Pair(new PeerPoseProgram(List.of(),List.of()),program);
  var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);var grant=new AvatarConstraints.Grant(UUID.randomUUID(),UUID.randomUUID(),new ActionId("test:pose"),a,b,AvatarConstraints.Kind.PROGRAMMABLE,point,0,1,1000,new AvatarConstraints.State(0,0,0,0,point));
  var packet=new AvatarConstraintWire.ProgramSet(7,grant,pair);assertEquals(packet,AvatarConstraintWire.decode(AvatarConstraintWire.encode(packet)));
  var base=new HashMap<String,BoneTransform>();for(var output:program.outputs()){String bone=output.target().split("\\.")[1];base.computeIfAbsent(bone,key->{var value=new BoneTransform();value.rx=key.contains("forearm")?-15:key.contains("shin")?15:5;value.ry=3;value.rz=-2;return value;});}
  for(double age:new double[]{0,3,9,18,30})for(int i=0;i<200;i++){
   double distance=i*.04;float speed=(i%101)/100f;var state=new AvatarConstraints.State(age,0,distance,speed,point);
   var actual=ClientPeerPoseProgram.apply(base,program,state);var expected=CarryPose.walking(base,TogetherMath.smooth(age/18),(float)(distance*2*Math.PI/1.45),speed);
   for(String bone:base.keySet()){var x=actual.get(bone);var y=expected.get(bone);assertEquals(y.rx,x.rx,0.0002,bone+" rx");assertEquals(y.ry,x.ry,0.0002,bone+" ry");assertEquals(y.rz,x.rz,0.0002,bone+" rz");}
  }
 }
}
