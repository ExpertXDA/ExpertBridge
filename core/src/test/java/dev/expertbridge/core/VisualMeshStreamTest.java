package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class VisualMeshStreamTest {
 static VisualMesh.Asset mesh(){
  var vertices=new ArrayList<VisualMesh.Vertex>();var faces=new ArrayList<VisualMesh.Triangle>();
  for(int n=0;n<600;n++){int i=vertices.size();float x=(n%30)*.01f;vertices.add(new VisualMesh.Vertex(x,0,0,0,0));vertices.add(new VisualMesh.Vertex(x+.005f,.01f,0,1,0));vertices.add(new VisualMesh.Vertex(x+.01f,0,.01f,1,1));faces.add(new VisualMesh.Triangle(i,i+1,i+2));}
  return new VisualMesh.Asset(new ActionId("consumer:surface"),List.of(new VisualMesh.Part("surface",vertices,faces)),new VisualMesh.Png(1,1,largePng()));
 }
 static byte[] largePng(){try{byte[] original=VisualMeshCodecTest.png();var out=new java.io.ByteArrayOutputStream();out.write(original,0,original.length-12);byte[] text=new byte[70000];Arrays.fill(text,(byte)65);text[4]=0;VisualMeshCodecTest.chunk(out,"tEXt",text);out.write(original,original.length-12,12);return out.toByteArray();}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}}
 static Asset asset(){return new Asset(new ActionId("consumer:prop"),List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,List.of(new Model("consumer:surface",1,Vec.ZERO,"surface")),1,View.ALWAYS,0,0)));}
 static Instance instance(UUID id){return new Instance(id,1,asset().id(),Attachment.entity("minecraft:overworld",UUID.randomUUID(),Bone.BODY_CENTER,Vec.ZERO),Transform.IDENTITY,List.of());}
 @Test void streamCrossesPacketBoundaryAndRequiresExactDigestOrderIdentity(){
  var value=mesh();var chunks=VisualMeshAssembly.chunks(value);assertTrue(chunks.size()>1);var assembly=new VisualMeshAssembly();VisualMesh.Asset received=null;
  for(var c:chunks){var frame=new VisualWire.Frame(7,c.index(),1000,c);byte[] bytes=VisualWire.encode(frame);assertTrue(bytes.length<Wire.MAX_BYTES);assertEquals(frame,VisualWire.decode(bytes));received=assembly.accept(c,1000);}
  assertEquals(value,received);assertEquals(0,assembly.pendingBytes());
  assertThrows(IllegalArgumentException.class,()->new VisualMeshAssembly().accept(chunks.get(1),1000));
  var first=chunks.getFirst();var bad=first.bytes();bad[bad.length-1]^=1;assembly.clear();assembly.accept(new VisualWire.MeshChunk(first.id(),first.sha256(),0,first.count(),first.totalBytes(),bad),1000);
  assertThrows(IllegalArgumentException.class,()->{for(int i=1;i<chunks.size();i++)assembly.accept(chunks.get(i),1000);});
  assembly.clear();assembly.accept(first,1000);assembly.expire(11001);assertEquals(0,assembly.pendingBytes());assertThrows(IllegalArgumentException.class,()->assembly.accept(chunks.get(1),11002));
 }
 @Test void serverStreamsResourcesBeforeDefinitionAndMasksAndOldViewersKeepNativeItem(){
  var now=new AtomicLong(1000);var bytes=new ArrayList<byte[]>();UUID viewer=UUID.randomUUID(),old=UUID.randomUUID(),id=UUID.randomUUID();var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),now::get);
  assertTrue(service.registerMesh(mesh()));service.register(asset());service.negotiate(viewer,7,3);service.negotiate(old,8,2);var instance=instance(id);assertFalse(service.put(old,instance));assertTrue(service.put(viewer,instance));
  assertTrue(service.heldMask(viewer,new HeldMask(id,"minecraft:book","consumer:tag",1,new Vec(0,-.4,-1))));assertTrue(service.heldPose(viewer,new HeldPose(id,Grip.TWO_HANDS,180)));
  var replica=new VisualReplica();replica.reset(7);boolean defined=false;for(int pass=0;pass<4;pass++){service.tick();for(var b:List.copyOf(bytes)){var f=VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload());if(f.epoch()!=7)continue;if(f.operation() instanceof VisualWire.Define){defined=true;assertEquals(1,replica.meshes().size());}if(f.operation() instanceof VisualWire.MeshChunk)assertFalse(defined);assertTrue(replica.accept(f,now.get()));}bytes.clear();now.addAndGet(1000);}
  assertEquals(mesh(),replica.meshes().get(mesh().id()));assertEquals(Grip.TWO_HANDS,replica.heldPoses().get(id).grip());
  service.remove(viewer,id);service.tick();for(var b:bytes){var f=VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload());if(f.epoch()==7)assertTrue(replica.accept(f,now.get()));}assertTrue(replica.masks().isEmpty());assertTrue(replica.heldPoses().isEmpty());
  assertFalse(replica.accept(new VisualWire.Frame(7,replica.sequence()+2,now.get(),new VisualWire.Heartbeat()),now.get()));assertTrue(replica.meshes().isEmpty());
 }
 @Test void v1AndV2OperationHeadersRemainIdenticalAndV3TagsCannotMasqueradeAsOldFrames(){
  assertEquals(1,VisualWire.encode(new VisualWire.Frame(1,0,0,new VisualWire.Clear()))[0]);
  var mask=new HeldMask(UUID.randomUUID(),"minecraft:book","consumer:tag",1,new Vec(0,-.4,-1));assertEquals(2,VisualWire.encode(new VisualWire.Frame(1,0,0,new VisualWire.Mask(mask)))[0]);
  var pose=new HeldPose(mask.instance(),Grip.TWO_HANDS,180);var encoded=VisualWire.encode(new VisualWire.Frame(1,0,0,new VisualWire.Pose(pose)));assertEquals(3,encoded[0]);encoded[0]=2;assertThrows(IllegalArgumentException.class,()->VisualWire.decode(encoded));
 }
 @Test void relayPreservesMasksMeshesAndPosesButScopesBackendDefinitionsAndReleasesOnlyItsLeases(){
  var bytes=new HashMap<UUID,List<byte[]>>();var now=new AtomicLong(1000);var service=new ServerVisuals(v->true,(v,b)->bytes.computeIfAbsent(v,k->new ArrayList<>()).add(b),now::get);var relay=new BackendVisualRelay(service);
  UUID first=UUID.randomUUID(),second=UUID.randomUUID(),id=UUID.randomUUID();var instance=instance(id);service.negotiate(first,11,3);service.negotiate(second,12,3);
  for(var viewer:List.of(first,second)){String backend=viewer.equals(first)?"one":"two";for(var chunk:VisualMeshAssembly.chunks(mesh()))relay.accept(viewer,backend,chunk);relay.accept(viewer,backend,new VisualWire.Define(asset()));relay.accept(viewer,backend,new VisualWire.Put(instance));relay.accept(viewer,backend,new VisualWire.Mask(new HeldMask(id,"minecraft:book","consumer:tag",1,new Vec(0,-.4,-1))));relay.accept(viewer,backend,new VisualWire.Pose(new HeldPose(id,Grip.TWO_HANDS,180)));}
  var replicas=new HashMap<UUID,VisualReplica>();for(var viewer:List.of(first,second)){var replica=new VisualReplica();replica.reset(viewer.equals(first)?11:12);replicas.put(viewer,replica);}
  for(int pass=0;pass<4;pass++){service.tick();for(var viewer:List.of(first,second))for(var b:bytes.getOrDefault(viewer,List.of()))assertTrue(replicas.get(viewer).accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),now.get()));bytes.clear();now.addAndGet(1000);}
  var one=replicas.get(first);var two=replicas.get(second);assertEquals(1,one.meshes().size());assertEquals(1,two.meshes().size());assertEquals(1,one.masks().size());assertEquals(1,two.heldPoses().size());assertNotEquals(one.assets().keySet(),two.assets().keySet());assertTrue(one.assets().keySet().iterator().next().value().startsWith("consumer:"));
  relay.disconnect(first);assertEquals(1,service.diagnostics().get("instances"));assertEquals(1,service.diagnostics().get("assets"));relay.disconnect(second);assertEquals(0,service.diagnostics().get("instances"));assertEquals(0,service.diagnostics().get("assets"));
 }
 @Test void addingAnInstanceDuringAnInflightMeshDoesNotRestartTheStream(){
  var bytes=new ArrayList<byte[]>();var now=new AtomicLong(1000);UUID viewer=UUID.randomUUID();var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),now::get);service.registerMesh(mesh());service.register(asset());service.negotiate(viewer,5,3);service.put(viewer,instance(UUID.randomUUID()));service.tick();service.put(viewer,instance(UUID.randomUUID()));now.addAndGet(1000);service.tick();
  long firstChunks=bytes.stream().map(b->VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()).operation()).filter(op->op instanceof VisualWire.MeshChunk c&&c.index()==0).count();assertEquals(1,firstChunks);
 }
 @Test void activeSlowStreamsRemainValidButIdleAndAbsoluteLimitsExpire() {
  var chunks=VisualMeshAssembly.chunks(mesh()); assertTrue(chunks.size()>=3);
  var live=new VisualMeshAssembly(); VisualMesh.Asset completed=null;
  for(int i=0;i<chunks.size();i++) completed=live.accept(chunks.get(i),i*9000L);
  assertEquals(mesh(),completed); // Total elapsed exceeds 10 s, each gap is below 10 s.
  var idle=new VisualMeshAssembly(); idle.accept(chunks.getFirst(),0);
  assertThrows(IllegalArgumentException.class,()->idle.accept(chunks.get(1),10001));
  byte[] data=new byte[16*VisualWire.MeshChunk.CHUNK_BYTES]; String hash=VisualMeshAssembly.sha256(data);
  var bounded=new VisualMeshAssembly(); var id=new ActionId("test:bounded");
  for(int i=0;i<=13;i++) bounded.accept(new VisualWire.MeshChunk(id,hash,i,16,data.length,new byte[VisualWire.MeshChunk.CHUNK_BYTES]),i*9000L);
  assertThrows(IllegalArgumentException.class,()->bounded.accept(new VisualWire.MeshChunk(id,hash,14,16,data.length,new byte[VisualWire.MeshChunk.CHUNK_BYTES]),126000));
 }
}
