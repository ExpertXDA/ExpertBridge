package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AuthoredPeerBaseNegotiationTest {
 @Test void capabilityRequiresMatchingOffersBothProgramAndBaseAndIsClearedOnReconnect(){
  UUID viewer=UUID.randomUUID();List<byte[]> sent=new ArrayList<>();
  var service=new ServerAvatarConstraints(v->true,(v,b)->sent.add(b),()->100L,e->{throw e;},(v,t,a,o,h,r)->true);
  service.negotiate(viewer,7,AvatarConstraints.VERSION);
  var baseAck=new AvatarWire.Features(7,new Avatars.Support(AvatarWire.AUTHORED_PEER_BASE_ACK_VERSION,Set.of()));
  assertTrue(service.consumeAuthoredPeerBaseFeatures(viewer,7,baseAck));assertFalse(service.authoredPeerBaseSupported(viewer));
  service.offerAuthoredPeerBase(viewer,7);
  assertEquals(AvatarWire.AUTHORED_PEER_BASE_OFFER_VERSION,((AvatarWire.Features)AvatarWire.decode(((Wire.AvatarData)Wire.decode(sent.getLast())).payload())).support().version());
  service.consumeAuthoredPeerBaseFeatures(viewer,7,new AvatarWire.Features(8,baseAck.support()));assertFalse(service.authoredPeerBaseSupported(viewer));
  service.consumeAuthoredPeerBaseFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.AUTHORED_PEER_BASE_ACK_VERSION,Set.of(Avatars.Capability.STATIC_QUADS))));assertFalse(service.authoredPeerBaseSupported(viewer));
  service.consumeAuthoredPeerBaseFeatures(viewer,7,baseAck);assertFalse(service.authoredPeerBaseSupported(viewer),"base alone cannot enable a program");
  service.offerPoseProgram(viewer,7);service.consumePoseProgramFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.PEER_PROGRAM_ACK_VERSION,Set.of())));assertTrue(service.authoredPeerBaseSupported(viewer));
  service.negotiate(viewer,8,AvatarConstraints.VERSION);assertFalse(service.authoredPeerBaseSupported(viewer));
 }
 @Test void selectorScalarHasDiscreteBooleanContract(){
  assertEquals(Animations.ScalarUnit.UNITLESS,AvatarRigSchema.unit("peer.authoredBase"));assertTrue(AvatarRigSchema.isDiscrete("peer.authoredBase"));
  AvatarRigSchema.validateValue("peer.authoredBase",0);AvatarRigSchema.validateValue("peer.authoredBase",1);
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateValue("peer.authoredBase",2));
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateValue("peer.authoredBase",Double.NaN));
 }
}
