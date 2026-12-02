package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CameraLocalLookTest {
 final UUID actor=UUID.randomUUID();final ActionId owner=new ActionId("test:local_look");
 Cameras.LocalLook look(){return new Cameras.LocalLook(.13f,-60,60,-45,45,Cameras.Perspective.ALL);}
 Cameras.Pose pose(){return new Cameras.Pose(actor,Visuals.Bone.HEAD,0,.25,0,0,0,0).withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY).withLocalLook(look());}
 @Test void boundsAndOnlyExplicitCompatiblePose(){
  for(float bad:new float[]{0,-1,1.01f,Float.NaN,Float.POSITIVE_INFINITY})assertThrows(IllegalArgumentException.class,()->new Cameras.LocalLook(bad,-60,60,-45,45,Cameras.Perspective.ALL));
  for(float[] b:new float[][]{{-181,60,-45,45},{-60,181,-45,45},{1,60,-45,45},{-60,-1,-45,45},{0,0,-45,45},{-60,60,-91,45},{-60,60,-45,91},{-60,60,1,45},{-60,60,-45,-1},{-60,60,0,0},{Float.NaN,60,-45,45},{-60,60,-45,Float.POSITIVE_INFINITY}})
   assertThrows(IllegalArgumentException.class,()->new Cameras.LocalLook(.13f,b[0],b[1],b[2],b[3],Cameras.Perspective.ALL));
  assertThrows(NullPointerException.class,()->new Cameras.LocalLook(.13f,-60,60,-45,45,null));
  assertThrows(IllegalArgumentException.class,()->new Cameras.Pose(actor,null,0,0,0,0,0,0).withLocalLook(look()));
  assertThrows(IllegalArgumentException.class,()->new Cameras.Pose(null,null,0,0,0,0,0,0).withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY).withLocalLook(look()));
  assertThrows(IllegalArgumentException.class,()->new Cameras.Pose(actor,null,0,0,0,0,0,0,null,null,null,new Cameras.Control(Cameras.Authority.FREE_TOUCH_HELD,UUID.randomUUID(),true,true)).withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY).withLocalLook(look()));
  assertEquals(Cameras.Perspective.FIRST_PERSON_ONLY,pose().perspective());assertEquals(Cameras.Perspective.ALL,pose().localLook().inputPerspective());
 }
 @Test void scopedWireRoundtripBoundsTruncationAndLegacyDefaults(){
  var message=new CameraWire.Set(9,UUID.randomUUID(),3,pose(),false,10000);byte[] bytes=CameraWire.encode(message);
  assertEquals(5,bytes[0]);assertTrue(bytes.length<=768);assertEquals(message,CameraWire.decode(bytes));
  for(int i=0;i<bytes.length;i++){byte[] truncated=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->CameraWire.decode(truncated));}
  assertThrows(IllegalArgumentException.class,()->CameraWire.decode(new byte[769]));
  for(int offset:new int[]{21,17,13,9,5}){byte[] bad=bytes.clone();ByteBuffer.wrap(bad).putFloat(bad.length-offset,Float.NaN);assertThrows(IllegalArgumentException.class,()->CameraWire.decode(bad));}
  byte[] bad=bytes.clone();bad[bad.length-1]=99;assertThrows(IllegalArgumentException.class,()->CameraWire.decode(bad));
  assertThrows(IllegalArgumentException.class,()->CameraWire.decode(Arrays.copyOf(bytes,bytes.length+1)));
  var legacy=new Cameras.Pose(actor,null,1,2,3,4,5,6);var old=(CameraWire.Set)CameraWire.decode(CameraWire.encode(new CameraWire.Set(9,actor,1,legacy,false,1000)));assertNull(old.pose().localLook());assertEquals(Cameras.Perspective.ALL,old.pose().perspective());assertEquals(1,CameraWire.encode(old)[0]);
 }
 @Test void explicitSupportOwnActorNoTelemetryAndPolicyMutationRetires(){
  var sent=new ArrayList<CameraWire.Message>();var input=new ArrayList<Cameras.Pointer>();var service=new ServerCameras(p->true,(p,b)->sent.add(CameraWire.decode(((Wire.CameraData)Wire.decode(b)).payload())),()->1,e->{throw e;});service.onPointer(input::add);
  for(int version:new int[]{4,5}){service.negotiate(actor,1,version);assertFalse(service.localLookSupported(actor));assertThrows(IllegalStateException.class,()->service.start(actor,owner,pose(),false,10000));assertTrue(sent.isEmpty());}
  service.negotiate(actor,1,6);assertTrue(service.localLookSupported(actor));
  assertThrows(IllegalArgumentException.class,()->service.start(actor,owner,pose(),true,10000));assertTrue(sent.isEmpty());
  UUID token=service.start(actor,owner,pose(),false,10000);assertTrue(service.update(actor,token,pose(),false,10000));
  service.receive(actor,new CameraWire.Pointer(1,token,1,10,10));assertTrue(input.isEmpty(),"Local look never authorizes telemetry");
  var changed=pose().withLocalLook(new Cameras.LocalLook(.2f,-60,60,-45,45,Cameras.Perspective.ALL));
  assertThrows(IllegalArgumentException.class,()->service.update(actor,token,changed,false,10000));assertInstanceOf(CameraWire.Stop.class,sent.getLast());assertFalse(service.update(actor,token,pose(),false,10000));
  UUID current=service.start(actor,owner,pose(),false,10000);assertThrows(IllegalArgumentException.class,()->service.update(actor,current,pose(),true,10000));assertInstanceOf(CameraWire.Stop.class,sent.getLast());
  var remote=new Cameras.Pose(UUID.randomUUID(),Visuals.Bone.HEAD,0,.25,0,0,0,0).withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY).withLocalLook(look());assertThrows(IllegalArgumentException.class,()->service.start(actor,owner,remote,false,10000));
 }
 @Test void invalidNewStartPreservesOldButInvalidUpdateRetires(){
  var sent=new ArrayList<CameraWire.Message>();var service=new ServerCameras(p->true,(p,b)->sent.add(CameraWire.decode(((Wire.CameraData)Wire.decode(b)).payload())),()->1,e->{throw e;});service.negotiate(actor,1,6);UUID token=service.start(actor,owner,pose(),false,1000);
  assertThrows(IllegalArgumentException.class,()->service.start(actor,owner,pose(),true,1000));assertTrue(service.update(actor,token,pose(),false,1000));
  assertThrows(IllegalArgumentException.class,()->service.update(actor,token,pose().withLocalLook(null),false,1000));assertInstanceOf(CameraWire.Stop.class,sent.getLast());assertFalse(service.update(actor,token,pose(),false,1000));
 }
 @Test void legacyBasicValidationPrecedesLookupAndDoesNotRetireKnownToken(){
  for(int version:new int[]{4,5,6}){
   var sent=new ArrayList<CameraWire.Message>();var service=new ServerCameras(p->true,(p,b)->sent.add(CameraWire.decode(((Wire.CameraData)Wire.decode(b)).payload())),()->1,e->{throw e;});service.negotiate(actor,1,version);
   var legacy=new Cameras.Pose(actor,null,0,0,0,0,0,0);UUID token=service.start(actor,owner,legacy,false,1000);
   for(UUID viewer:new UUID[]{actor,UUID.randomUUID()})for(UUID candidate:new UUID[]{token,UUID.randomUUID()}){
    int count=sent.size();
    for(int lease:new int[]{49,30001})assertThrows(IllegalArgumentException.class,()->service.update(viewer,candidate,legacy,false,lease));
    assertThrows(NullPointerException.class,()->service.update(viewer,candidate,null,false,1000));
    assertEquals(count,sent.size(),"Basic argument errors must neither send nor retire");
    assertTrue(service.update(actor,token,legacy,false,1000),"Known legacy token survives invalid caller arguments");
   }
   assertFalse(service.update(actor,UUID.randomUUID(),legacy,false,1000));
  }
  var service=new ServerCameras(p->true,(p,b)->{},()->1,e->{throw e;});service.negotiate(actor,1,6);UUID token=service.start(actor,owner,pose(),false,1000);
  assertThrows(IllegalArgumentException.class,()->service.update(actor,token,pose(),false,49));assertTrue(service.update(actor,token,pose(),false,1000),"Basic validation also preserves a LocalLook token; policy mutation remains fail-closed");
 }
}
