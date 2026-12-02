package dev.expertbridge.api;
import java.util.*;
/** Leased control of a viewer's OWN local actor, driven only by an existing owned animation timeline. */
public interface ActorControl {
 int VERSION=10;
 /** INPUT_FREEZE blocks movement input and zeros local velocity, without taking ownership of position, orientation or physics flags. */
 enum RootMode { OFFSET, PROFILE_ROOT, INPUT_SCALE, SERVER_FOLLOW, INPUT_FREEZE, PEER_SYNC, PEER_SYNC_NOCLIP }
 record Reference(UUID target,long generation,UUID animationSession) {
  public Reference {Objects.requireNonNull(target);Objects.requireNonNull(animationSession);if(generation<1)throw new IllegalArgumentException("Target generation");}
 }
 record Origin(String world,double x,double y,double z,float yaw) {
  public Origin {if(world==null||!world.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||world.length()>192||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>30000000||!Float.isFinite(yaw)||Math.abs(yaw)>36000)throw new IllegalArgumentException("Actor root origin");}
 }
 record Trajectory(Reference reference,Origin origin,RootMode mode,float inputScale) {
  public Trajectory(Reference reference,Origin origin,RootMode mode){this(reference,origin,mode,1);}
  public Trajectory {Objects.requireNonNull(reference);Objects.requireNonNull(origin);Objects.requireNonNull(mode);if(!Float.isFinite(inputScale)||inputScale<0||inputScale>1)throw new IllegalArgumentException("Input scale");}
 }
 /** Snapshot only: source ownership has actually dispatched for this viewer. No lease or ACK is created.
  * Optional default preserves old implementors; prepare/start always recheck authority. */
 default boolean sourceReady(UUID player,ActionId owner,Reference reference){return false;}
 boolean supported(UUID player);
 /** Whether input freeze without position, orientation or physics-flag overrides was negotiated. */
 default boolean inputFreezeSupported(UUID player){return false;}
 /** Separately negotiated sync to the latest owned server peer sample, without client interpolation. */
 default boolean peerSyncSupported(UUID player){return false;}
 /** Server peer sync with a scoped client noPhysics/noGravity lease; independently negotiated. */
 default boolean peerSyncNoclipSupported(UUID player){return false;}
 /** Optional server-side staged lease API. Uses existing INPUT_SCALE wire semantics, not physical readiness. */
 default boolean stagingSupported(UUID player){return false;}
 /** Prepare the owned timeline using only input scaling. No trajectory/root/physics application yet; existing leases are rejected. INPUT_SCALE still disables sprint on the client. */
 default UUID prepare(UUID player,ActionId owner,UUID scene,Trajectory desired,float preparationInputScale,int leaseMillis){throw new UnsupportedOperationException("Staged actor control unavailable");}
 /** Genuine ACK of the current input-only preparation sequence; never the physical activation ACK. */
 default boolean preparationReady(UUID player,UUID token){return false;}
 /** One-way activation of an ACKed preparation. Emits a NEW sequence; ready remains false until its ACK. */
 default boolean activatePrepared(UUID player,UUID token,int leaseMillis){throw new UnsupportedOperationException("Staged actor control unavailable");}
 /** Caller must own the referenced animation and have current gameplay consent for this actor/scene. */
 UUID start(UUID player,ActionId owner,UUID scene,Trajectory trajectory,int leaseMillis);
 /** Renews/updates desired trajectory. While preparing, emitted control remains input-only and needs a fresh preparation ACK. */
 boolean update(UUID player,UUID token,Trajectory trajectory,int leaseMillis);
 /** Only a current applied/activated sequence ACK is ready; input-only staging ACK is separate. */
 boolean ready(UUID player,UUID token);
 void stop(UUID player,UUID token);
 void stopOwner(ActionId owner);
}
