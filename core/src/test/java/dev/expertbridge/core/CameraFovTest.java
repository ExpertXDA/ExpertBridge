package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CameraFovTest {
 @Test void sourceMinimumBlendAllPhases(){
  for(float base:new float[]{30,70,81.9f,82,100,170})for(int i=-100;i<15000;i++){
   double age=i/100.;float t=(float)Math.clamp(age/24,0,1);double weight=t*t*(3f-2f*t);
   assertEquals(base+(Math.max(82.,base)-base)*weight,CameraFov.blend(base,82,weight),0);
  }
  assertEquals(70,CameraFov.blend(70,82,null));assertEquals(70,CameraFov.blend(70,82,Double.NaN));assertEquals(70,CameraFov.blend(70,82,1.01));assertEquals(70,CameraFov.blend(70,82,-.01));
 }
 @Test void schemaRoundTripAndBounds(){
  var pose=new Cameras.Pose(UUID.randomUUID(),Visuals.Bone.HEAD,0,.25,0,0,0,0,null,new Cameras.Orbit(.13f,-90,90),new Cameras.Fov(82,"camera.fovWeight"));
  var m=new CameraWire.Set(2,UUID.randomUUID(),1,pose,false,1000);assertEquals(m,CameraWire.decode(CameraWire.encode(m)));
  AvatarRigSchema.validateValue("camera.fovWeight",.5);
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateValue("camera.fovWeight",1.1));
  assertThrows(IllegalArgumentException.class,()->new Cameras.Fov(Float.NaN,"x"));assertThrows(IllegalArgumentException.class,()->new Cameras.Fov(171,"x"));assertThrows(IllegalArgumentException.class,()->new Cameras.Fov(82,"x".repeat(97)));
  assertThrows(IllegalArgumentException.class,()->new Cameras.Pose(null,null,0,0,0,0,0,0,null,null,new Cameras.Fov(82,"x")));
 }
 @Test void rejectsOldCameraSchema(){
  UUID player=UUID.randomUUID();var service=new ServerCameras(p->true,(p,b)->{},()->0,e->{throw e;});service.negotiate(player,1,3);assertFalse(service.supported(player));service.negotiate(player,1,Cameras.VERSION);assertTrue(service.supported(player));
 }
}
