package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HeldVisualTest {
 @Test void proxyPreservesV11VisualBatchesInOrder(){
  UUID player=UUID.randomUUID(),token=UUID.randomUUID();String secret=Base64.getEncoder().encodeToString(new byte[32]);
  var wire=new InternalWire(secret,"one");var sent=new ArrayList<InternalWire.Frame>();
  var remote=new RemoteApi("one",secret,(p,b)->sent.add(wire.decode(b)),e->{throw e;});remote.join(player);
  UUID challenge=sent.getFirst().token();byte[] nonce=java.nio.ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.SYNC,player,token,0,nonce)));
  byte[] state=java.nio.ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(7).put((byte)0).put((byte)1).array();
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.STATE,player,token,1,state)));
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.VERSION,player,token,2,Wire.encode(new Wire.VisualFeatures(7,11)))));
  var key=new ActionId("example:book");remote.visuals().register(new Asset(key,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,List.of(new Model("minecraft:book",1,Vec.ZERO)),1,View.ALWAYS,0,0))));
  UUID id=UUID.randomUUID();assertTrue(remote.visuals().put(player,new Instance(id,1,key,Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of())));
  sent.clear();remote.tick();
  var internal=sent.stream().filter(f->f.kind()==InternalWire.VISUAL_BATCH).toList();
  assertEquals(1,internal.size());
  var frames=((Wire.VisualBatch)Wire.decode(internal.getFirst().payload())).frames().stream().map(VisualWire::decode).toList();
  assertEquals(3,frames.size());assertInstanceOf(VisualWire.Clear.class,frames.get(0).operation());
  assertInstanceOf(VisualWire.Define.class,frames.get(1).operation());assertInstanceOf(VisualWire.Put.class,frames.get(2).operation());
 }
 @Test void negotiatedExtensionKeepsV1WireAndRestoresOnRemoveAndResync(){
  UUID viewer=UUID.randomUUID(),id=UUID.randomUUID();var bytes=new ArrayList<byte[]>();var service=new ServerVisuals(p->true,(p,b)->bytes.add(b),()->1000);
  var key=new ActionId("example:book");service.register(new Asset(key,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,List.of(new Model("minecraft:book",1,Vec.ZERO)),1,View.ALWAYS,0,0))));
  service.negotiate(viewer,8,1);var instance=new Instance(id,1,key,Attachment.entity("minecraft:overworld",viewer,Bone.BODY_CENTER,Vec.ZERO),Transform.IDENTITY,List.of());assertTrue(service.put(viewer,instance));
  var mask=new HeldMask(id,"minecraft:book","example:manuscript",1,new Vec(0,-.65,-.85));assertFalse(service.heldMask(viewer,mask));service.tick();
  for(var b:bytes)assertEquals(1,((Wire.VisualData)Wire.decode(b)).payload()[0]);bytes.clear();
  service.negotiate(viewer,8,2);service.negotiate(viewer,8,1);assertEquals(2,service.version(viewer));assertTrue(service.heldMask(viewer,mask));service.tick();
  var replica=new VisualReplica();replica.reset(8);for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),1000));assertEquals(mask,replica.masks().get(id));
  bytes.clear();assertTrue(service.put(viewer,new Instance(id,2,key,instance.attachment(),Transform.IDENTITY,List.of())));service.tick();
  for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),1001));assertTrue(replica.masks().isEmpty(),"New generation must release old selector");
  service.snapshot(viewer);bytes.clear();service.tick();for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),1002));assertTrue(replica.masks().isEmpty());
  service.remove(viewer,id);bytes.clear();service.tick();for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),1001));assertTrue(replica.masks().isEmpty());
  replica.reset(9);assertTrue(replica.instances().isEmpty());assertTrue(replica.masks().isEmpty());
 }
 @Test void oldElevenByteProxyStateThenOptionalFeaturesPacketPreservesCompatibility(){
  UUID player=UUID.randomUUID(),token=UUID.randomUUID();String secret=Base64.getEncoder().encodeToString(new byte[32]);var wire=new InternalWire(secret,"one");
  var sent=new ArrayList<InternalWire.Frame>();var remote=new RemoteApi("one",secret,(p,b)->sent.add(wire.decode(b)),e->{throw e;});remote.join(player);UUID challenge=sent.getFirst().token();byte[] nonce=java.nio.ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.SYNC,player,token,0,nonce)));
  byte[] state=java.nio.ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(7).put((byte)0).put((byte)1).array();
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.STATE,player,token,1,state)));assertEquals(ClientState.ACTIVE,remote.state(player));assertEquals(1,remote.visuals().version(player));
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.VERSION,player,token,2,Wire.encode(new Wire.VisualFeatures(6,2)))));assertEquals(1,remote.visuals().version(player));
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.VERSION,player,token,3,Wire.encode(new Wire.VisualFeatures(7,2)))));assertEquals(2,remote.visuals().version(player));
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.STATE,player,token,4,state)));assertEquals(2,remote.visuals().version(player));
  remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.VERSION,player,token,5,Wire.encode(new Wire.Hello(Wire.PROTOCOL,"1.2.0-dev.21")))));assertEquals("1.2.0-dev.21",remote.clientVersion(player).orElseThrow());
 }
 @Test void selectorsAndUnsafeCameraPositionsRejected(){
  UUID id=UUID.randomUUID();assertThrows(IllegalArgumentException.class,()->new HeldMask(id,"minecraft:book","../bad",1,new Vec(0,-.65,-.8)));
  assertThrows(IllegalArgumentException.class,()->new HeldMask(id,"minecraft:book","example:book",1,new Vec(0,0,-.1)));
  var frame=new VisualWire.Frame(1,1,1,new VisualWire.Mask(new HeldMask(id,"minecraft:book","example:book",1,new Vec(0,-.65,-.8))));var encoded=VisualWire.encode(frame);assertEquals(2,encoded[0]);assertEquals(frame,VisualWire.decode(encoded));encoded[0]=1;assertThrows(IllegalArgumentException.class,()->VisualWire.decode(encoded));
 }
}
