package dev.expertbridge.core;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class VisualVisibilityTest {
 @Test void glidingKeepsTheExternalAwakeningExceptForItsArmDecorations() {
  var rig = new ActionId("expertmagic:effects/awakening/lux/native_essentia/rig");
  assertTrue(VisualVisibility.playerMagicRig(rig));
  assertTrue(VisualVisibility.playerMagicRig(new ActionId("expertmagic:essentia_flow_v1/ignis")));
  assertFalse(VisualVisibility.playerMagicRig(new ActionId("expertmagic:effects/cast/rig")));
  assertTrue(VisualVisibility.hiddenDuringGlide(true,VisualVisibility.filterOwner(true,true,false),Bone.ROOT));
  assertFalse(VisualVisibility.hiddenDuringGlide(true,VisualVisibility.filterOwner(true,false,false),Bone.TORSO));
  assertFalse(VisualVisibility.hiddenDuringGlide(true,VisualVisibility.filterOwner(false,true,false),Bone.TORSO));
  assertFalse(VisualVisibility.hiddenDuringGlide(true,VisualVisibility.filterOwner(true,true,true),Bone.TORSO));
  assertTrue(VisualVisibility.hiddenDuringGlide(true,false,Bone.LEFT_ARM));
  assertTrue(VisualVisibility.hiddenDuringGlide(true,false,Bone.RIGHT_ARM));
  assertFalse(VisualVisibility.hiddenDuringGlide(false,true,Bone.RIGHT_ARM));
 }
 @Test void thirdPersonAndOtherPlayersKeepWorldPartsAndHideOwnerCameraMarkers(){
  for(boolean own:new boolean[]{false,true})for(boolean detached:new boolean[]{false,true})for(View view:View.values())for(Kind kind:Kind.values())
   assertEquals(view != View.FIRST_PERSON,VisualVisibility.visible(view,kind,VisualVisibility.filterOwner(own,false,detached)));
  for(View view:View.values())for(Kind kind:Kind.values())assertEquals(view != View.FIRST_PERSON,VisualVisibility.visible(view,kind,VisualVisibility.filterOwner(false,true,false)));
 }
 @Test void detachedCameraNeverUsesFirstPersonSafetyEvenWithFirstPersonOption(){assertFalse(VisualVisibility.filterOwner(true,true,true));}
 @Test void firstPersonHidesCollarButAlwaysKeepsCocoon(){
  assertTrue(VisualVisibility.filterOwner(true,true,false));
  assertFalse(VisualVisibility.visible(View.THIRD_PERSON,Kind.MODEL,true));
  assertFalse(VisualVisibility.visible(View.CAMERA_SAFE,Kind.MODEL,true));
  assertTrue(VisualVisibility.visible(View.CAMERA_SAFE,Kind.RIBBON,true));
  for(Kind kind:Kind.values())assertTrue(VisualVisibility.visible(View.ALWAYS,kind,true));
 }
 @Test void movingRibbonCrossingEyeIsDetectedWithoutHidingRemoteSegments(){
  assertTrue(VisualVisibility.nearCamera(-1,0,0,1,0,0,0,0,0,.35));
  assertFalse(VisualVisibility.nearCamera(-1,1,0,1,1,0,0,0,0,.35));
  assertFalse(VisualVisibility.nearCamera(2,0,0,3,0,0,0,0,0,.35));
 }
 @Test void zeroLengthRibbonHasFiniteCameraDecision(){assertTrue(VisualVisibility.nearCamera(0,0,0,0,0,0,0,0,0,.35));assertFalse(VisualVisibility.nearCamera(1,0,0,1,0,0,0,0,0,.35));}
}
