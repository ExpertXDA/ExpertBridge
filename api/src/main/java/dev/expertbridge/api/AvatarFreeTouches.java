package dev.expertbridge.api;
import java.util.*;
import java.util.function.*;
/** Generic leased, server-authoritative free touch. Independent of paused-scene pet IK. */
public interface AvatarFreeTouches {
 int VERSION=3;
 int RELEASE_VERSION=VERSION;
 int ADVERTISED_VERSION=VERSION;
 record Settings(boolean autoExpressions,float headMotion,float emotionStrength,AvatarPickVolume pick,Set<Integer> scrollZones,int modes){
  public static final Settings DEFAULT=new Settings(true,.65f,.85f);
  public Settings(boolean autoExpressions,float headMotion,float emotionStrength){this(autoExpressions,headMotion,emotionStrength,AvatarPickVolume.EMPTY,Set.of(),1);}
  public Settings{bound(headMotion,0,1);bound(emotionStrength,0,1);Objects.requireNonNull(pick);scrollZones=Set.copyOf(scrollZones);if(modes<1||modes>256||scrollZones.size()>128||scrollZones.stream().anyMatch(z->z<0||z>127))throw new IllegalArgumentException("Reaction input policy");}
 }

 record State(long sequence,int serial,int zone,int side,int mode,boolean held,float dragX,float dragY,float dragZ,float aimX,float aimY,long elapsedTicks,float bodyYaw,float headYaw,float pitch,double contactX,double contactY,double contactZ,AvatarReactionProgram program){
  public State(long sequence,int serial,int zone,int side,int mode,boolean held,float dragX,float dragY,float dragZ,float aimX,float aimY,long elapsedTicks,float bodyYaw,float headYaw,float pitch,double contactX,double contactY,double contactZ){this(sequence,serial,zone,side,mode,held,dragX,dragY,dragZ,aimX,aimY,elapsedTicks,bodyYaw,headYaw,pitch,contactX,contactY,contactZ,AvatarReactionProgram.EMPTY);}
  public State(long sequence,int serial,int zone,int side,int mode,boolean held,float dragX,float dragY,float dragZ,float aimX,float aimY,long elapsedTicks,float bodyYaw,float headYaw,float pitch){this(sequence,serial,zone,side,mode,held,dragX,dragY,dragZ,aimX,aimY,elapsedTicks,bodyYaw,headYaw,pitch,0,0,0);}
  public static final State IDLE=new State(0,0,-1,1,0,false,0,0,0,0,0,0,0,0,0);
  public State{Objects.requireNonNull(program);if(sequence<0||serial<0||zone< -1||zone>127||side!= -1&&side!=1||mode<0||mode>255||elapsedTicks<0||elapsedTicks>12000)throw new IllegalArgumentException("Free touch state");bound(dragX,-1.5f,1.5f);bound(dragY,-1.5f,1.5f);bound(dragZ,-1.5f,1.5f);bound(aimX,-32,32);bound(aimY,-32,32);bound(bodyYaw,-180,180);bound(headYaw,-180,180);bound(pitch,-65,65);for(double coordinate:new double[]{contactX,contactY,contactZ})if(!Double.isFinite(coordinate)||Math.abs(coordinate)>8)throw new IllegalArgumentException("Free touch contact bound");}
  public State withProgram(AvatarReactionProgram selected){return new State(sequence,serial,zone,side,mode,held,dragX,dragY,dragZ,aimX,aimY,elapsedTicks,bodyYaw,headYaw,pitch,contactX,contactY,contactZ,selected);}
 }
 record Grant(UUID token,UUID scene,ActionId owner,AvatarContacts.BindingRef actor,AvatarContacts.BindingRef target,long revision,int leaseMillis,boolean inputEnabled,Settings settings,State state){
  public Grant{Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);Objects.requireNonNull(actor);Objects.requireNonNull(target);Objects.requireNonNull(settings);Objects.requireNonNull(state);if(actor.actor().equals(target.actor())||actor.token().equals(target.token())||revision<1)throw new IllegalArgumentException("Free touch participants");AvatarContacts.lease(leaseMillis);}
 }
 /** Explicit participant withdrawal is independent of ordinary input rate limits. */
 enum Kind { RELEASE,PRESS,HELD,MODE,STOP }
 record Input(UUID viewer,UUID token,UUID scene,ActionId owner,long sequence,Kind kind,int value){public Input{Objects.requireNonNull(viewer);Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);Objects.requireNonNull(kind);if(sequence<1||value<0||value>255||kind==Kind.STOP&&value!=0)throw new IllegalArgumentException("Free touch input");}}
 boolean supported(UUID viewer);
 default boolean releaseSupported(UUID viewer){return false;}
 UUID start(UUID viewer,ActionId owner,UUID scene,AvatarContacts.BindingRef actor,AvatarContacts.BindingRef target,boolean inputEnabled,Settings settings,State state,int leaseMillis,BooleanSupplier authorized);
 boolean update(UUID viewer,UUID token,State state,int leaseMillis);
 /** Immediately revokes input, retaining only the already evaluated recipient reaction. */
 default void release(UUID viewer,UUID token){stop(viewer,token);}
 enum TailState { NONE, RELEASE_SENT, RELEASED }
 /** Exact released-only storage state. Never grants input, camera or actor authority. */
 default TailState tailState(UUID viewer,ActionId owner,UUID scene,UUID releasedToken){return TailState.NONE;}
 /** Cancel only older queued/retry appearance work after a newer save; cannot undo in-flight packets. */
 default boolean invalidateTailAppearance(UUID viewer,ActionId owner,UUID scene,UUID releasedToken,long savedRevision){return false;}
 default boolean updateTailAppearance(UUID viewer,ActionId owner,UUID scene,UUID releasedToken,long visualRevision,MutableHumanoidAppearance appearance){return false;}
 void stop(UUID viewer,UUID token);void stopOwner(ActionId owner);
 Subscription onInput(ActionId owner,Consumer<Input> listener);
 static void bound(float v,float min,float max){if(!Float.isFinite(v)||v<min||v>max)throw new IllegalArgumentException("Free touch numeric bound");}
}
