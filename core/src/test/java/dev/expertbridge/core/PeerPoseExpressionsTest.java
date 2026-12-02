package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerPoseExpressionsTest {
 @Test void evaluatesAUserSuppliedWaveAgainstOneSample(){
  var expr=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0),WorldVisuals.Term.operation(WorldVisuals.Op.SIN),WorldVisuals.Term.constant(10),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY),WorldVisuals.Term.parameter(1),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY)));
  var program=new PeerPoseProgram(List.of(PeerPoseProgram.Signal.PATH_LENGTH_BLOCKS,PeerPoseProgram.Signal.SPEED_NORMALIZED),List.of(new PeerPoseProgram.Output("bone.left_leg.rx",expr)));
  var state=new AvatarConstraints.State(3,0,Math.PI/2,.5f,new AvatarConstraints.Point(0,0,0));
  assertEquals(5,PeerPoseExpressions.evaluate(program,state).get("bone.left_leg.rx"),1e-9);
  byte[] encoded=WorldCodec.encode(program);assertEquals(program,WorldCodec.decode(encoded));assertThrows(IllegalArgumentException.class,()->WorldCodec.decode(Arrays.copyOf(encoded,encoded.length-1)));assertThrows(IllegalArgumentException.class,()->WorldCodec.decode(Arrays.copyOf(encoded,encoded.length+1)));
  var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var arm=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,1,2,3,4,5,6);var pair=new PeerPoseProgram.Pair(program,program,new PeerPoseProgram.ArmLink(arm,arm,10));
  var grant=new AvatarConstraints.Grant(UUID.randomUUID(),UUID.randomUUID(),new ActionId("test:pose"),a,b,AvatarConstraints.Kind.PROGRAMMABLE,new AvatarConstraints.Point(0,0,0),0,1,1000,state);
  var packet=new AvatarConstraintWire.ProgramSet(7,grant,pair);byte[] bytes=AvatarConstraintWire.encode(packet);assertEquals(packet,AvatarConstraintWire.decode(bytes));assertThrows(IllegalArgumentException.class,()->AvatarConstraintWire.decode(Arrays.copyOf(bytes,bytes.length-1)));assertThrows(IllegalArgumentException.class,()->AvatarConstraintWire.decode(Arrays.copyOf(bytes,bytes.length+1)));assertThrows(IllegalArgumentException.class,()->LegacyAvatarConstraintWire.decode(bytes));
  assertThrows(UnsupportedOperationException.class,()->PeerPoseExpressions.evaluate(program,state).clear());
 }
 @Test void rejectsUnboundInputStatefulSignalsAndUnregisteredTargets(){
  var unbound=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(1)));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(PeerPoseProgram.Signal.ELAPSED_TICKS),List.of(new PeerPoseProgram.Output("bone.head.rx",unbound))));
  for(var op:List.of(WorldVisuals.Op.TIME,WorldVisuals.Op.INDEX,WorldVisuals.Op.RANDOM))assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",new WorldVisuals.Expr(List.of(WorldVisuals.Term.operation(op)))))));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("face.smile",WorldVisuals.Expr.constant(1)))));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(PeerPoseProgram.Signal.SPEED_NORMALIZED,PeerPoseProgram.Signal.SPEED_NORMALIZED),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(1)))));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,Float.NaN,0,0,0,0,0));assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.ArmLink(new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,0,0,0,0,0,0),new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.RIGHT,0,0,0,0,0,0),0));
 }
 @Test void weightsRoundTripAndInvalidValuesFailClosed(){
  var state=new AvatarConstraints.State(0,0,0,.25f,new AvatarConstraints.Point(0,0,0));
  var program=new PeerPoseProgram(List.of(PeerPoseProgram.Signal.SPEED_NORMALIZED),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(30),new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0))))));
  assertEquals(program,WorldCodec.decode(WorldCodec.encode(program)));
  var value=PeerPoseExpressions.evaluateBlended(program,state).get("bone.head.rx");assertEquals(30,value.value());assertEquals(.25,value.weight());
  for(double weight:new double[]{-.01,1.01}){var invalid=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(1),WorldVisuals.Expr.constant(weight))));assertThrows(IllegalArgumentException.class,()->PeerPoseExpressions.evaluateBlended(invalid,state));}
  var shared=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(20),WorldVisuals.Expr.constant(.5))),WorldVisuals.Expr.constant(.5));assertEquals(.25,PeerPoseExpressions.evaluateBlended(shared,state).get("bone.head.rx").weight());assertEquals(shared,WorldCodec.decode(WorldCodec.encode(shared)));
  var badShared=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(1))),WorldVisuals.Expr.constant(1.01));assertThrows(IllegalArgumentException.class,()->PeerPoseExpressions.evaluateBlended(badShared,state));
  var unbound=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0)));assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(1),unbound))));
 }
 @Test void fullSegmentedPoseFitsTheNegotiatedProgramEnvelope(){
  var outputs=new ArrayList<PeerPoseProgram.Output>();for(String bone:List.of("root","body","chest","head","right_leg","left_leg","right_shin","left_shin","right_arm","left_arm","right_forearm","left_forearm"))for(String channel:List.of("rx","ry","rz"))outputs.add(new PeerPoseProgram.Output("bone."+bone+"."+channel,WorldVisuals.Expr.constant(0)));
  var program=new PeerPoseProgram(List.of(),outputs,WorldVisuals.Expr.constant(.5));var empty=new PeerPoseProgram(List.of(),List.of());var pair=new PeerPoseProgram.Pair(empty,program);
  var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);var grant=new AvatarConstraints.Grant(UUID.randomUUID(),UUID.randomUUID(),new ActionId("test:pose"),a,b,AvatarConstraints.Kind.PROGRAMMABLE,point,0,1,1000,new AvatarConstraints.State(0,0,0,0,point));var packet=new AvatarConstraintWire.ProgramSet(7,grant,pair);
  var bytes=AvatarConstraintWire.encode(packet);assertTrue(bytes.length<=AvatarConstraintWire.MAX_PACKET);assertEquals(packet,AvatarConstraintWire.decode(bytes));
 }
 @Test void intermediateValuesAreBoundedOrderedAndSharedAcrossOutputs(){
  var phase=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(0),WorldVisuals.Term.constant(2),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY)));
  var wave=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(1),WorldVisuals.Term.operation(WorldVisuals.Op.SIN)));
  var output=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(2),WorldVisuals.Term.constant(10),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY)));
  var p=new PeerPoseProgram(List.of(PeerPoseProgram.Signal.PATH_LENGTH_BLOCKS),List.of(new PeerPoseProgram.Output("bone.head.rx",output),new PeerPoseProgram.Output("bone.head.ry",output)),WorldVisuals.Expr.constant(.5),List.of(phase,wave));
  var state=new AvatarConstraints.State(0,0,Math.PI/4,0,new AvatarConstraints.Point(0,0,0));var result=PeerPoseExpressions.evaluateBlended(p,state);
  assertEquals(10,result.get("bone.head.rx").value(),1e-9);assertEquals(10,result.get("bone.head.ry").value(),1e-9);assertEquals(.5,result.get("bone.head.rx").weight());assertEquals(p,WorldCodec.decode(WorldCodec.encode(p)));
  var forward=new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(1)));assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(PeerPoseProgram.Signal.PATH_LENGTH_BLOCKS),List.of(),WorldVisuals.Expr.constant(1),List.of(forward)));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(),WorldVisuals.Expr.constant(1),Collections.nCopies(PeerPoseProgram.MAX_VARIABLES+1,WorldVisuals.Expr.constant(0))));
  assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(),WorldVisuals.Expr.constant(1),List.of(new WorldVisuals.Expr(List.of(WorldVisuals.Term.operation(WorldVisuals.Op.RANDOM))))));
  var terms=new ArrayList<WorldVisuals.Term>();terms.add(WorldVisuals.Term.constant(1));for(int i=0;i<63;i++)terms.add(WorldVisuals.Term.operation(WorldVisuals.Op.NEGATE));var atLimit=new WorldVisuals.Expr(terms);
  assertDoesNotThrow(()->new PeerPoseProgram(List.of(),List.of(),WorldVisuals.Expr.constant(1),List.of(atLimit,atLimit)));
  terms.add(WorldVisuals.Term.operation(WorldVisuals.Op.NEGATE));var overLimit=new WorldVisuals.Expr(terms);assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram(List.of(),List.of(),WorldVisuals.Expr.constant(1),List.of(atLimit,overLimit)));
 }
}
