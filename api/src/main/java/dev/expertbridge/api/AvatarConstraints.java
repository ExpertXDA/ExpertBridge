package dev.expertbridge.api;
import java.util.*;
import java.util.function.BooleanSupplier;
/** Bounded peer constraints evaluated in the existing segmented-avatar frame, never another renderer. */
public interface AvatarConstraints {
 int VERSION=2;
 enum Kind { PROGRAMMABLE }
 record Point(double x,double y,double z){public Point{for(double v:new double[]{x,y,z})if(!Double.isFinite(v)||Math.abs(v)>30000000)throw new IllegalArgumentException("Peer coordinate");}}
 record State(double elapsed,float heading,double distance,float speed,Point follower){
  public State{Objects.requireNonNull(follower);if(!Double.isFinite(elapsed)||elapsed<0||elapsed>1e12||!Float.isFinite(heading)||Math.abs(heading)>1e9||!Double.isFinite(distance)||distance<0||distance>1e12||!Float.isFinite(speed)||speed<0||speed>1)throw new IllegalArgumentException("Peer state bounds");}
 }
 record Grant(UUID token,UUID scene,ActionId owner,AvatarContacts.BindingRef leader,AvatarContacts.BindingRef follower,Kind kind,Point from,float fromYaw,long revision,int leaseMillis,State state){
  public Grant{Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);Objects.requireNonNull(leader);Objects.requireNonNull(follower);Objects.requireNonNull(kind);Objects.requireNonNull(from);Objects.requireNonNull(state);if(leader.actor().equals(follower.actor())||leader.token().equals(follower.token())||!Float.isFinite(fromYaw)||Math.abs(fromYaw)>1e9||revision<1)throw new IllegalArgumentException("Peer identity");AvatarContacts.lease(leaseMillis);}
 }
 boolean supported(UUID viewer);
 /** Separately negotiated peer-frame expressions; unsupported implementations refuse. */
 default boolean poseProgramSupported(UUID viewer){return false;}
 /** The peer program can use the scene's authored bones as its base. Check for every viewer
  * before setting the scene scalar {@code peer.authoredBase} to 1; absent capability means
  * the client retains the original native-pose behavior. */
 default boolean authoredPeerBaseSupported(UUID viewer){return false;}
 default UUID startProgrammed(UUID viewer,ActionId owner,UUID scene,AvatarContacts.BindingRef first,AvatarContacts.BindingRef second,Point from,float fromYaw,State state,int leaseMillis,BooleanSupplier authorized,PeerPoseProgram.Pair program){throw new UnsupportedOperationException("Peer pose programs unavailable");}
 /** Separately negotiated extended program with bounded actor-local arm goals. */
 default boolean advancedPoseProgramSupported(UUID viewer){return false;}
 default UUID startAdvanced(UUID viewer,ActionId owner,UUID scene,AvatarContacts.BindingRef first,AvatarContacts.BindingRef second,Point from,float fromYaw,State state,int leaseMillis,BooleanSupplier authorized,PeerPoseProgram.Advanced program){throw new UnsupportedOperationException("Advanced peer pose programs unavailable");}
 default boolean rootedPoseProgramSupported(UUID viewer){return false;}
 default UUID startRooted(UUID viewer,ActionId owner,UUID scene,AvatarContacts.BindingRef first,AvatarContacts.BindingRef second,Point from,float fromYaw,State state,int leaseMillis,BooleanSupplier authorized,PeerPoseProgram.Rooted program){throw new UnsupportedOperationException("Rooted peer pose programs unavailable");}
 /** Separate opt-in; old implementations and unnegotiated peers stay STRICT. */
 default boolean relativePresentationSupported(UUID viewer){return false;}
 /** Relative presentation for non-rooted programmable peer poses, separately negotiated. */
 default boolean relativeProgramPresentationSupported(UUID viewer){return false;}
 default boolean updateRelative(UUID viewer,UUID token,ActionId owner,State state,int leaseMillis,RelativePresentationPolicy policy,PairedPresentationSnapshot snapshot,RelativePresentationSources sources){return false;}
 boolean update(UUID viewer,UUID token,State state,int leaseMillis);
 boolean ready(UUID viewer,UUID token);
 void stop(UUID viewer,UUID token);void stopOwner(ActionId owner);
}
