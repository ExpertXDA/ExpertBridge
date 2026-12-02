package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NativeAppearanceBindingTest {
 @Test void nativeLaneCannotEvictOrAuthorizeForeground(){
  UUID viewer=UUID.randomUUID(),actor=UUID.randomUUID();var s=new ServerAvatars(x->true,(x,y)->{},()->100L);s.negotiate(viewer,1,new Avatars.Support(Avatars.VERSION,EnumSet.allOf(Avatars.Capability.class)));
  var nativeOwner=new ActionId("appearance:global");var sceneOwner=new ActionId("scene:active");
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1);
  var n=new Avatars.Profile("appearance.skin",Avatars.Mode.NATIVE_APPEARANCE,Set.of(),List.of(),recipe);
  assertFalse(n.required().contains(Avatars.Capability.FULL_REPLACEMENT));assertTrue(n.required().contains(Avatars.Capability.NATIVE_APPEARANCE));assertEquals(n,AvatarProfiles.decode(AvatarProfiles.encode(n)));
  var r=new Avatars.Profile("scene.skin",Avatars.Mode.REPLACE,Set.of(),List.of(),recipe);
  String nh=s.registerProfile(nativeOwner,n),rh=s.registerProfile(sceneOwner,r);var placement=new Avatars.Placement("minecraft:overworld",0,0,0,0,.9375f);
  var nb=s.bind(viewer,actor,nativeOwner,nh,1000,placement);s.ready(viewer,new AvatarWire.Ready(1,nb));assertFalse(s.admitsRig("appearance",actor,viewer));
  var rb=s.bind(viewer,actor,sceneOwner,rh,1000,placement);s.ready(viewer,new AvatarWire.Ready(1,rb));assertFalse(s.ownedReady(viewer,nb.token(),actor,nativeOwner,nh,1));assertTrue(s.admitsRig("scene",actor,viewer));
  s.unbind(viewer,rb.token());assertTrue(s.ownedReady(viewer,nb.token(),actor,nativeOwner,nh,1));
  var other=new ActionId("other:owner");String hash=s.registerProfile(other,new Avatars.Profile("other.skin",Avatars.Mode.NATIVE_APPEARANCE,Set.of(),List.of(),recipe));assertThrows(IllegalStateException.class,()->s.bind(viewer,actor,other,hash,1000,placement));
 }
}
