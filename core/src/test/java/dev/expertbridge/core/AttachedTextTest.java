package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class AttachedTextTest {
 @Test void boundedProfileRoundTripAndCapability(){
  var glyph=new AttachedText.Glyph(0,Avatars.Anchor.HEAD,0,-.25F,0,"в™Ґ",true,true,true);
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1);
  var profile=new Avatars.Profile("glyph",Avatars.Mode.REPLACE,Set.of(),List.of(),recipe,List.of(glyph));
  assertTrue(profile.required().contains(Avatars.Capability.ATTACHED_TEXT));byte[] bytes=AvatarProfiles.encode(profile);assertEquals(profile,AvatarProfiles.decode(bytes));
  for(int i=0;i<bytes.length;i++){byte[] bad=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->AvatarProfiles.decode(bad));}
  assertThrows(IllegalArgumentException.class,()->AttachedText.validate(List.of(glyph,glyph)));
  assertThrows(IllegalArgumentException.class,()->new AttachedText.Glyph(32,Avatars.Anchor.HEAD,0,0,0,"x",false,false,false));
  assertThrows(IllegalArgumentException.class,()->new AttachedText.Glyph(0,Avatars.Anchor.HEAD,0,0,0,"\n",false,false,false));
  assertTrue(AttachedText.sample(glyph,Map.of()).isEmpty());
  assertEquals(0xff123456,AttachedText.sample(glyph,Map.of("glyph.0.alpha",1D,"glyph.0.size",.02,"glyph.0.red",18D,"glyph.0.green",52D,"glyph.0.blue",86D)).orElseThrow().argb());
  assertThrows(IllegalArgumentException.class,()->AttachedText.sample(glyph,Map.of("glyph.0.alpha",2D)));
 }
 @Test void cameraConstraintWireAndOldPeerRejected(){
  UUID actor=UUID.randomUUID(),peer=UUID.randomUUID();
  var constraints=new CameraConstraints("camera.offsetWeight",0,.035F,-.14F,.04F,peer,Visuals.Bone.HEAD,0,-.25F,0,.28125F,.28125F,.28125F,.065F,.12F);
  var pose=new Cameras.Pose(actor,Visuals.Bone.HEAD,0,.25,0,0,0,0,constraints);
  var set=new CameraWire.Set(7,UUID.randomUUID(),1,pose,false,1000);byte[] bytes=CameraWire.encode(set);assertEquals(set,CameraWire.decode(bytes));assertTrue(bytes.length>128);assertInstanceOf(Wire.CameraData.class,Wire.decode(Wire.encode(new Wire.CameraData(bytes))));
  for(int i=0;i<bytes.length;i++){byte[] bad=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->CameraWire.decode(bad));}
  var service=new ServerCameras(p->true,(p,b)->{},()->0L,e->{throw e;});service.negotiate(actor,7,1);assertFalse(service.supported(actor));service.negotiate(actor,7,Cameras.VERSION);assertTrue(service.supported(actor));
 }
}
