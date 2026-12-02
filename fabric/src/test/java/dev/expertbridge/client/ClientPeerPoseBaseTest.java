package dev.expertbridge.client;

import java.util.Map;
import java.util.List;
import dev.expertbridge.api.*;
import dev.expertbridge.avatar.model.BoneTransform;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientPeerPoseBaseTest {
 @Test void baseIsOptInAndRequiresNegotiatedProgram(){
  assertEquals(ClientPeerPoseBase.Choice.NATIVE,ClientPeerPoseBase.select(Map.of(),true,true));
  assertEquals(ClientPeerPoseBase.Choice.NATIVE,ClientPeerPoseBase.select(Map.of("peer.authoredBase",0d),true,false));
  assertEquals(ClientPeerPoseBase.Choice.AUTHORED,ClientPeerPoseBase.select(Map.of("peer.authoredBase",1d),true,true));
  assertEquals(ClientPeerPoseBase.Choice.REJECT,ClientPeerPoseBase.select(Map.of("peer.authoredBase",1d),true,false));
  assertEquals(ClientPeerPoseBase.Choice.REJECT,ClientPeerPoseBase.select(Map.of("peer.authoredBase",1d),false,true));
  assertEquals(ClientPeerPoseBase.Choice.REJECT,ClientPeerPoseBase.select(Map.of("peer.authoredBase",Double.NaN),true,true));
 }
 @Test void programBlendsOnAuthoredPoseAndPreservesUnaffectedBones(){
  var head=new BoneTransform();head.ry=37;var arm=new BoneTransform();arm.rx=20;
  var base=ClientPeerPoseBase.prepare(ClientPeerPoseBase.Choice.AUTHORED,()->{throw new AssertionError("native pose must not be queried");},Map.of("head",head,"left_arm",arm),-80);
  var program=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.left_arm.rx",WorldVisuals.Expr.constant(60),WorldVisuals.Expr.constant(.5))));
  var result=ClientPeerPoseProgram.apply(base,program,new AvatarConstraints.State(0,0,0,0,new AvatarConstraints.Point(0,0,0)));
  assertEquals(37,result.get("head").ry);assertEquals(40,result.get("left_arm").rx);assertEquals(20,arm.rx);assertEquals(37,head.ry);
  var nativeHead=new BoneTransform();nativeHead.ry=5;
  var nativeBase=ClientPeerPoseBase.prepare(ClientPeerPoseBase.Choice.NATIVE,()->new java.util.HashMap<>(Map.of("head",nativeHead)),Map.of("head",head),-80);
  assertEquals(-80,nativeBase.get("head").ry);assertEquals(5,nativeHead.ry);
 }
}
