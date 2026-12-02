package dev.expertbridge.client;
import dev.expertbridge.api.ActorControl;

/** Policy only: input-only modes never enter the actor-root or physics-lease path. */
final class ClientActorControlMode {
 private ClientActorControlMode(){}
 static boolean inputOnly(ActorControl.RootMode mode){return mode==ActorControl.RootMode.INPUT_SCALE||mode==ActorControl.RootMode.SERVER_FOLLOW||mode==ActorControl.RootMode.INPUT_FREEZE||mode==ActorControl.RootMode.PEER_SYNC;}
 static boolean zeroVelocity(ActorControl.RootMode mode){return mode==ActorControl.RootMode.SERVER_FOLLOW||mode==ActorControl.RootMode.INPUT_FREEZE||mode==ActorControl.RootMode.PEER_SYNC;}
 static boolean fixView(ActorControl.RootMode mode){return mode==ActorControl.RootMode.SERVER_FOLLOW;}
}
