package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Minimal generic program for authority and lease tests. */
final class PeerProgramFixture {
 private PeerProgramFixture() {}
 static final PeerPoseProgram.Pair PROGRAM = new PeerPoseProgram.Pair(
   new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(0)))),
   new PeerPoseProgram(List.of(),List.of()));
 static void negotiate(ServerAvatarConstraints service,UUID viewer,long epoch) {
  service.negotiate(viewer,epoch,AvatarConstraints.VERSION);
  service.offerPoseProgram(viewer,epoch);
  service.consumePoseProgramFeatures(viewer,epoch,new AvatarWire.Features(epoch,new Avatars.Support(AvatarWire.PEER_PROGRAM_ACK_VERSION,Set.of())));
 }
 static UUID start(ServerAvatarConstraints service,UUID viewer,ActionId owner,UUID scene,
                   AvatarContacts.BindingRef a,AvatarContacts.BindingRef b,AvatarConstraints.Point from,
                   float yaw,AvatarConstraints.State state,int lease,BooleanSupplier authorized) {
  return service.startProgrammed(viewer,owner,scene,a,b,from,yaw,state,lease,authorized,PROGRAM);
 }
}
