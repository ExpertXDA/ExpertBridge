package dev.expertbridge.client;
import dev.expertbridge.api.AvatarConstraints;
import java.util.UUID;

/** Exact owner-supplied sample only; never interpolate or extrapolate the physical actor. */
final class PeerSyncPosition {
 private PeerSyncPosition(){}
 static AvatarConstraints.Point select(AvatarConstraints.Grant grant,UUID actor,UUID scene){
  return grant!=null&&grant.scene().equals(scene)&&grant.follower().actor().equals(actor)?grant.state().follower():null;
 }
}
