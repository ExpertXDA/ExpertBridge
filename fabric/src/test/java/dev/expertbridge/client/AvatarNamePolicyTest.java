package dev.expertbridge.client;

import dev.expertbridge.api.Avatars;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AvatarNamePolicyTest {
 private static Avatars.Profile profile(Avatars.Mode mode, Double nameTag) {
  var parameters = new EnumMap<Avatars.Parameter, Double>(Avatars.Parameter.class);
  if(nameTag != null) parameters.put(Avatars.Parameter.NAME_TAG, nameTag);
  return new Avatars.Profile("test",mode,Set.of(),List.of(),new Avatars.HumanoidRecipe(parameters,Avatars.RootAnchor.CENTER,0,"",1));
 }
 @Test void omittedAndZeroSuppressAdmittedReplacementNameAndScore() {
  for(Double value : Arrays.asList(null,0D)) {
   var p=profile(Avatars.Mode.REPLACE,value);
   assertTrue(AvatarNamePolicy.suppress(true,false,p));
  }
 }
 @Test void explicitOnePreservesNativeSubmission() {
  assertFalse(AvatarNamePolicy.suppress(true,false,profile(Avatars.Mode.REPLACE,1D)));
 }
 @Test void ordinaryAndUnadmittedDoNotHideLabels() {
  for(boolean invisible:new boolean[]{false,true}) {
   assertFalse(AvatarNamePolicy.suppress(false,invisible,null));
   assertFalse(AvatarNamePolicy.suppress(false,invisible,profile(Avatars.Mode.REPLACE,0D)));
  }
 }
 @Test void nativeAppearanceWithoutReplacementFrameRetainsVanillaPolicy() {
  assertFalse(AvatarNamePolicy.suppress(false,false,profile(Avatars.Mode.NATIVE_APPEARANCE,0D)));
 }
 @Test void unbindingRestoresLabelsAndRebindingDoesNotLeak() {
  var p=profile(Avatars.Mode.REPLACE,0D);
  assertTrue(AvatarNamePolicy.suppress(true,false,p));
  assertFalse(AvatarNamePolicy.suppress(false,false,p));
  assertFalse(AvatarNamePolicy.suppress(true,false,profile(Avatars.Mode.REPLACE,1D)));
 }
 @Test void invisibleAdmittedReplacementAlwaysSuppresses() {
  assertTrue(AvatarNamePolicy.suppress(true,true,profile(Avatars.Mode.REPLACE,1D)));
  assertTrue(AvatarNamePolicy.suppress(true,true,null));
 }
 @Test void absentProfileDoesNotInventPolicy() {
  assertFalse(AvatarNamePolicy.suppress(true,false,null));
 }
}
