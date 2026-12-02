package dev.expertbridge.client;
import dev.expertbridge.api.ActorControl.RootMode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientActorControlModeTest {
 @Test void freezeIsInputOnlyZerosMotionAndKeepsView(){
  assertTrue(ClientActorControlMode.inputOnly(RootMode.INPUT_FREEZE));assertTrue(ClientActorControlMode.zeroVelocity(RootMode.INPUT_FREEZE));assertFalse(ClientActorControlMode.fixView(RootMode.INPUT_FREEZE));
  assertTrue(ClientActorControlMode.inputOnly(RootMode.SERVER_FOLLOW));assertTrue(ClientActorControlMode.fixView(RootMode.SERVER_FOLLOW));
  assertTrue(ClientActorControlMode.inputOnly(RootMode.INPUT_SCALE));assertFalse(ClientActorControlMode.zeroVelocity(RootMode.INPUT_SCALE));
  assertTrue(ClientActorControlMode.inputOnly(RootMode.PEER_SYNC));assertTrue(ClientActorControlMode.zeroVelocity(RootMode.PEER_SYNC));assertFalse(ClientActorControlMode.fixView(RootMode.PEER_SYNC));
  for(var mode:new RootMode[]{RootMode.OFFSET,RootMode.PROFILE_ROOT,RootMode.PEER_SYNC_NOCLIP})assertFalse(ClientActorControlMode.inputOnly(mode));
 }
}
