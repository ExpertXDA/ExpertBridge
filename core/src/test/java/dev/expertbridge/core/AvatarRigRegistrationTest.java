package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AvatarRigRegistrationTest {
 private ServerAnimations service(){return new ServerAnimations(()->0L,(p,b)->fail("Unexpected network"),id->null,name->true,error->fail(error));}
 @Test void exactBuiltinMayBeUsedFromConsumerNamespace(){
  var service=service();var owner=service.owner("LovsPlayer");var rig=AvatarRigSchema.rig();
  assertEquals(rig,owner.registerRig(rig));
  var clip=new Clip(new ActionId("lovsplayer:fixture"),rig,1000,List.of(),List.of(),List.of(new ScalarTrack("bone.head.rx",ScalarUnit.DEGREES,CurveInterpolation.LINEAR,List.of(new ScalarKey(0,0),new ScalarKey(1000,30)))),0,1000);
  assertDoesNotThrow(()->owner.registerClip(clip));owner.close();
 }
 @Test void builtinNameDoesNotPermitModifiedContractOrForeignClipOwner(){
  var service=service();var owner=service.owner("LovsPlayer");var builtin=AvatarRigSchema.rig();var fake=new Rig(builtin.id(),builtin.version()+1,builtin.bones());
  assertThrows(IllegalArgumentException.class,()->owner.registerRig(fake));
  assertThrows(IllegalArgumentException.class,()->owner.registerClip(new Clip(new ActionId("lovsplayer:fake"),fake,1000,List.of())));
  assertThrows(IllegalArgumentException.class,()->owner.registerClip(new Clip(new ActionId("other:foreign"),builtin,1000,List.of())));owner.close();
 }
}
