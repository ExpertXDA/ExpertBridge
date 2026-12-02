package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdvancedPeerProgramTest {
 private static PeerPoseProgram.Advanced program(){
  var empty=new PeerPoseProgram(List.of(),List.of());var reference=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.RIGHT,0,0,0,-30,0,0);
  return new PeerPoseProgram.Advanced(empty,empty,null,List.of(new PeerPoseProgram.ArmGoal(reference,0,1,.3f,1,18)),List.of());
 }
 private static AvatarWire.Features features(long epoch,int version){return new AvatarWire.Features(epoch,new Avatars.Support(version,Set.of()));}
 @Test void negotiatedProgramSurvivesUpdatesAndRevokesWithConsent(){
  UUID viewer=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:advanced");var first=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var second=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);var state=new AvatarConstraints.State(0,0,0,0,point);
  var sent=new ArrayList<Wire.Packet>();long[] now={0};boolean[] consent={true};var service=new ServerAvatarConstraints(v->true,(v,p)->sent.add(Wire.decode(p)),()->now[0],e->{throw e;},(v,t,a,o,h,r)->true);
  service.negotiate(viewer,7,AvatarConstraints.VERSION);assertFalse(service.advancedPoseProgramSupported(viewer));assertTrue(service.consumeAdvancedFeatures(viewer,7,features(7,AvatarWire.ADVANCED_PEER_ACK_VERSION)));assertFalse(service.advancedPoseProgramSupported(viewer));
  assertThrows(UnsupportedOperationException.class,()->service.startAdvanced(viewer,owner,scene,first,second,point,0,state,1000,()->true,program()));
  service.offerAdvancedPose(viewer,7);service.consumeAdvancedFeatures(viewer,7,features(6,AvatarWire.ADVANCED_PEER_ACK_VERSION));assertFalse(service.advancedPoseProgramSupported(viewer));
  service.consumeAdvancedFeatures(viewer,7,features(7,AvatarWire.ADVANCED_PEER_ACK_VERSION));assertTrue(service.advancedPoseProgramSupported(viewer));
  UUID token=service.startAdvanced(viewer,owner,scene,first,second,point,0,state,1000,()->consent[0],program());var initial=peer(sent.getLast());assertInstanceOf(AvatarConstraintWire.AdvancedSet.class,initial);assertEquals(program(),((AvatarConstraintWire.AdvancedSet)initial).program());assertFalse(service.ready(viewer,token));
  assertTrue(service.update(viewer,token,state,1000));var repeated=(AvatarConstraintWire.AdvancedSet)peer(sent.getLast());assertEquals(2,repeated.grant().revision());
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,1));assertFalse(service.ready(viewer,token));service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,2));assertTrue(service.ready(viewer,token));
  now[0]=100;assertTrue(service.update(viewer,token,state,1000));assertInstanceOf(AvatarConstraintWire.Set.class,peer(sent.getLast()));
  now[0]=500;assertTrue(service.update(viewer,token,state,1000));assertInstanceOf(AvatarConstraintWire.AdvancedSet.class,peer(sent.getLast()));
  consent[0]=false;service.tick();assertInstanceOf(AvatarConstraintWire.Stop.class,peer(sent.getLast()));assertFalse(service.update(viewer,token,state,1000));
  service.negotiate(viewer,8,AvatarConstraints.VERSION);assertFalse(service.advancedPoseProgramSupported(viewer));service.consumeAdvancedFeatures(viewer,8,features(7,AvatarWire.ADVANCED_PEER_ACK_VERSION));assertFalse(service.advancedPoseProgramSupported(viewer));
 }
 @Test void wireAndGoalValidationRemainBounded(){
  var point=new AvatarConstraints.Point(0,0,0);var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var grant=new AvatarConstraints.Grant(UUID.randomUUID(),UUID.randomUUID(),new ActionId("test:advanced"),a,b,AvatarConstraints.Kind.PROGRAMMABLE,point,0,1,1000,new AvatarConstraints.State(0,0,0,0,point));
  var message=new AvatarConstraintWire.AdvancedSet(7,grant,program());byte[] encoded=AvatarConstraintWire.encode(message);assertEquals(message,AvatarConstraintWire.decode(encoded));assertThrows(IllegalArgumentException.class,()->AvatarConstraintWire.decode(Arrays.copyOf(encoded,encoded.length-1)));
  var goal=program().firstGoals().getFirst();assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.Advanced(program().first(),program().second(),null,List.of(goal,goal),List.of()));
  var link=new PeerPoseProgram.ArmLink(goal.reference(),new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,0,0,0,0,0,0),12);assertThrows(IllegalArgumentException.class,()->new PeerPoseProgram.Advanced(program().first(),program().second(),link,List.of(goal),List.of()));
 }
 @Test void rootedProgramRequiresItsOwnNegotiationAndIsReplayedUntilAcknowledged(){
  UUID viewer=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:root");var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);var state=new AvatarConstraints.State(0,0,0,0,point);
  var z=WorldVisuals.Expr.constant(0);var root=new PeerRootProgram(List.of(),List.of(),z,z,z,z);var rooted=new PeerPoseProgram.Rooted(program(),root);var sent=new ArrayList<Wire.Packet>();
  var service=new ServerAvatarConstraints(v->true,(v,p)->sent.add(Wire.decode(p)),()->0,e->{throw e;},(v,t,id,o,h,r)->true);service.negotiate(viewer,9,AvatarConstraints.VERSION);
  service.offerAdvancedPose(viewer,9);service.consumeAdvancedFeatures(viewer,9,features(9,AvatarWire.ADVANCED_PEER_ACK_VERSION));assertTrue(service.advancedPoseProgramSupported(viewer));assertFalse(service.rootedPoseProgramSupported(viewer));
  assertThrows(UnsupportedOperationException.class,()->service.startRooted(viewer,owner,scene,a,b,point,0,state,1000,()->true,rooted));
  service.offerRootedPose(viewer,9);service.consumeRootedFeatures(viewer,9,features(8,AvatarWire.ROOTED_PEER_ACK_VERSION));assertFalse(service.rootedPoseProgramSupported(viewer));service.consumeRootedFeatures(viewer,9,features(9,AvatarWire.ROOTED_PEER_ACK_VERSION));assertTrue(service.rootedPoseProgramSupported(viewer));
  UUID token=service.startRooted(viewer,owner,scene,a,b,point,0,state,1000,()->true,rooted);var set=(AvatarConstraintWire.RootedSet)peer(sent.getLast());assertEquals(rooted,set.program());assertEquals(set,AvatarConstraintWire.decode(AvatarConstraintWire.encode(set)));
  assertTrue(service.update(viewer,token,state,1000));assertInstanceOf(AvatarConstraintWire.RootedSet.class,peer(sent.getLast()));service.acknowledge(viewer,new AvatarConstraintWire.Ready(9,token,2));assertTrue(service.ready(viewer,token));assertTrue(service.update(viewer,token,state,1000));assertInstanceOf(AvatarConstraintWire.Set.class,peer(sent.getLast()));service.stop(viewer,token);assertInstanceOf(AvatarConstraintWire.Stop.class,peer(sent.getLast()));
  service.negotiate(viewer,10,AvatarConstraints.VERSION);assertFalse(service.rootedPoseProgramSupported(viewer));
 }
 private static AvatarConstraintWire.Message peer(Wire.Packet packet){return AvatarConstraintWire.decode(((Wire.AvatarConstraintData)packet).payload());}
}
