package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.CameraWire;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CameraViewControlTest {
 private final Cameras.Orbit source=new Cameras.Orbit(.13f,-90,90);
 @Test void firstPersonConsumesWithoutChangingAuthoredOrSeedingOrbit(){
  var c=new CameraViewControl();var id=UUID.randomUUID();c.mouse(id,source,true,15,20,500,500);
  assertEquals(new CameraViewControl.Angles(60,30),c.angles(id,source,60,30));
 }
 @Test void thirdPersonPreservesSourceFloatWrapClampAndSessionSeed(){
  var c=new CameraViewControl();var id=UUID.randomUUID();float yaw=179,pitch=89;
  assertEquals(new CameraViewControl.Angles(yaw,pitch),c.angles(id,source,yaw,pitch));
  var random=new java.util.Random(919);
  for(int i=0;i<10000;i++){
   double dx=(random.nextDouble()-.5)*2000,dy=(random.nextDouble()-.5)*2000;
   yaw=(yaw+(float)dx*.13f)%360;if(yaw>=180)yaw-=360;if(yaw< -180)yaw+=360;pitch=Math.clamp(pitch+(float)dy*.13f,-90,90);
   c.mouse(id,source,false,99,99,dx,dy);var a=c.angles(id,source,99,99);assertEquals(yaw,a.yaw());assertEquals(pitch,a.pitch());
  }
  c.mouse(id,source,true,0,0,100,100);assertEquals(new CameraViewControl.Angles(yaw,pitch),c.angles(id,source,0,0));
  c.mouse(id,source,false,0,0,Double.NaN,4);assertEquals(new CameraViewControl.Angles(yaw,pitch),c.angles(id,source,0,0));
  assertEquals(new CameraViewControl.Angles(-170,-90),c.angles(UUID.randomUUID(),source,190,-100));
  c.reset();assertEquals(new CameraViewControl.Angles(10,20),c.angles(id,source,10,20));
 }
 @Test void explicitOrbitWireRoundTripAndLegacyConstructors(){
  var actor=UUID.randomUUID();var pose=new Cameras.Pose(actor,Visuals.Bone.HEAD,0,.25,0,0,0,0,null,source);
  var packet=new CameraWire.Set(1,UUID.randomUUID(),1,pose,false,1000);assertEquals(packet,CameraWire.decode(CameraWire.encode(packet)));
  assertNull(new Cameras.Pose(actor,Visuals.Bone.HEAD,0,.25,0,0,0,0).orbit());
  assertThrows(IllegalArgumentException.class,()->new Cameras.Orbit(Float.NaN,-90,90));assertThrows(IllegalArgumentException.class,()->new Cameras.Orbit(.13f,-91,90));
 }
 @org.junit.jupiter.api.Test void explicitInitialOrbitOnlySeedsOnce(){
  var view=new CameraViewControl();var token=java.util.UUID.randomUUID();var orbit=new dev.expertbridge.api.Cameras.Orbit(.13f,-89,89,new dev.expertbridge.api.Cameras.OrbitSeed(270,25));
  var first=view.angles(token,orbit,15,5);org.junit.jupiter.api.Assertions.assertEquals(-90,first.yaw());org.junit.jupiter.api.Assertions.assertEquals(25,first.pitch());
  view.mouse(token,orbit,false,15,5,10,1000);var next=view.angles(token,orbit,99,55);org.junit.jupiter.api.Assertions.assertEquals(-88.7f,next.yaw());org.junit.jupiter.api.Assertions.assertEquals(89,next.pitch());
  var reset=view.angles(java.util.UUID.randomUUID(),orbit,0,0);org.junit.jupiter.api.Assertions.assertEquals(-90,reset.yaw());org.junit.jupiter.api.Assertions.assertEquals(25,reset.pitch());
 }
}
