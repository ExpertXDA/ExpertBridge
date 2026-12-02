package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerVisualsTest {
  @Test void audioSurvivesSceneRebuildExactlyOnceAndExpiresBeforeAdmission() {
    UUID viewer = UUID.randomUUID();
    var sent = new ArrayList<byte[]>();
    var now = new AtomicLong(1000);
    var service = new ServerVisuals(v -> true, (v, packet) -> sent.add(packet), now::get);
    service.negotiate(viewer, 1, Visuals.VERSION);
    String event = "test:exit";
    service.audioBankReady(viewer, new Wire.AudioBankReady(1,
        new AudioBank("test", "0".repeat(64), List.of(event)), true));
    assertTrue(service.playAudio(viewer, event, "minecraft:overworld", Vec.ZERO, 1, 1));
    service.snapshot(viewer);
    service.tick();
    service.tick();
    assertTrue(service.playAudio(viewer, event, "minecraft:overworld", Vec.ZERO, 1, 1));
    now.addAndGet(501);
    service.tick();
    long audible = sent.stream().map(Wire::decode).flatMap(packet ->
        ((Wire.VisualBatch) packet).frames().stream()).map(VisualWire::decode)
        .filter(frame -> frame.operation() instanceof VisualWire.AudioPlay).count();
    assertEquals(1, audible);
  }

  @Test void reservedBandwidthStillDeliversCuesWhenOrdinaryWindowIsFull() throws Exception {
    UUID viewer=UUID.randomUUID();var sent=new ArrayList<byte[]>();
    var service=new ServerVisuals(v->true,(v,b)->sent.add(b),()->1000L);
    service.negotiate(viewer,1,10);service.tick();sent.clear();
    var viewers=ServerVisuals.class.getDeclaredField("viewers");viewers.setAccessible(true);
    Object state=((Map<?,?>)viewers.get(service)).get(viewer);
    var bytes=state.getClass().getDeclaredField("bytes");bytes.setAccessible(true);bytes.setInt(state,262144-12288);
    var cue=new Cue(UUID.randomUUID(),null,null,"minecraft:overworld",Vec.ZERO,1,42,
        CueShape.RELEASE,0xffaa00,1,400,"",0,1);
    assertTrue(service.cue(viewer,cue));service.tick();
    assertTrue(frames(sent).stream().anyMatch(f->f.operation() instanceof VisualWire.CueEvent));
  }
  @Test void v11BatchesOrderedFramesAndV10KeepsIndividualPackets(){
    UUID modern=UUID.randomUUID(),legacy=UUID.randomUUID(),id=UUID.randomUUID();
    var packets=new HashMap<UUID,List<byte[]>>();
    var service=new ServerVisuals(v->true,(v,b)->packets.computeIfAbsent(v,k->new ArrayList<>()).add(b),()->1000L);
    service.register(asset());service.negotiate(modern,1,11);service.negotiate(legacy,2,10);
    assertTrue(service.put(modern,instance(id,1)));assertTrue(service.put(legacy,instance(id,1)));service.tick();
    var batch=assertInstanceOf(Wire.VisualBatch.class,Wire.decode(packets.get(modern).getFirst()));
    assertTrue(batch.frames().size()>=3);
    var replica=new VisualReplica();replica.reset(1);
    for(byte[] bytes:batch.frames()) assertTrue(replica.accept(VisualWire.decode(bytes),1000));
    assertTrue(replica.instances().containsKey(id));
    assertTrue(packets.get(legacy).stream().allMatch(bytes->Wire.decode(bytes) instanceof Wire.VisualData));
  }
  @Test void removedNodePathIsUnindexedBeforeOldParentDisappears(){
    UUID viewer=UUID.randomUUID(),parent=UUID.randomUUID(),child=UUID.randomUUID();
    var service=new ServerVisuals(v->true,(v,b)->{},()->1000L);
    service.register(asset());service.negotiate(viewer,1,10);
    assertTrue(service.put(viewer,instance(parent,1)));
    var node=new Node("body",true,Transform.IDENTITY,0,0,
      List.of(Attachment.node("minecraft:overworld",parent,"body",Vec.ZERO)),false);
    var attached=new Instance(child,1,ID,instance(child,1).attachment(),Transform.IDENTITY,List.of(node));
    assertTrue(service.put(viewer,attached));
    assertTrue(service.put(viewer,instance(child,1)));
    service.remove(viewer,parent);
    assertEquals(1L,service.diagnostics().get("instances"));
    service.remove(viewer,child);
    assertEquals(0L,service.diagnostics().get("instances"));
  }
  @Test void repeatedLowerFeatureVersionsDoNotResetAnEstablishedSession(){
    UUID viewer=UUID.randomUUID(),id=UUID.randomUUID();
    var service=new ServerVisuals(v->true,(v,b)->{},()->1000L);
    service.register(asset());service.negotiate(viewer,1,10);
    assertTrue(service.put(viewer,instance(id,1)));
    for(int version=9;version>=1;version--)service.negotiate(viewer,1,version);
    assertEquals(1L,service.diagnostics().get("snapshots"));
    assertEquals(1L,service.diagnostics().get("instances"));
    service.negotiate(viewer,2,10);
    assertEquals(2L,service.diagnostics().get("snapshots"));
    assertEquals(0L,service.diagnostics().get("instances"));
  }
  @Test void removingOneInstancePreservesOtherPendingAnimations(){
    UUID viewer=UUID.randomUUID(),first=UUID.randomUUID(),second=UUID.randomUUID();
    var bytes=new ArrayList<byte[]>();
    var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),()->1000L);
    service.register(asset());service.negotiate(viewer,1,5);
    assertTrue(service.put(viewer,instance(first,1)));assertTrue(service.put(viewer,instance(second,1)));
    for(UUID id:List.of(first,second))assertTrue(service.animateAt(viewer,
      new Animation(id,"body",List.of(new Keyframe(0,Transform.IDENTITY),new Keyframe(400,Transform.IDENTITY)),true),0));
    service.remove(viewer,first);service.tick();
    var animations=frames(bytes).stream().map(VisualWire.Frame::operation)
      .filter(VisualWire.TimedAnimate.class::isInstance).map(VisualWire.TimedAnimate.class::cast).toList();
    assertEquals(1,animations.size());assertEquals(second,animations.getFirst().animation().instance());
  }
  private static final ActionId ID=new ActionId("example:model");
  private static Asset asset(){return new Asset(ID,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,List.of(new Model("minecraft:diamond_block",1,Vec.ZERO)),1,View.ALWAYS,0,0)));}
  private static Instance instance(UUID id,long generation){return new Instance(id,generation,ID,Attachment.world("minecraft:overworld",new Vec(0,65,0)),Transform.IDENTITY,List.of());}
  private static List<VisualWire.Frame> frames(List<byte[]> bytes){return bytes.stream().map(b->VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload())).toList();}
  @Test void timedAnimationSurvivesSnapshotAndCueIsNotReplayed(){
    UUID viewer=UUID.randomUUID(),legacy=UUID.randomUUID(),id=UUID.randomUUID();
    var bytes=new HashMap<UUID,List<byte[]>>();var now=new AtomicLong(1000);
    var service=new ServerVisuals(v->true,(v,b)->bytes.computeIfAbsent(v,k->new ArrayList<>()).add(b),now::get);
    service.register(asset());service.negotiate(viewer,2,5);service.negotiate(legacy,3,4);
    service.put(viewer,instance(id,1));service.put(legacy,instance(id,1));
    var animation=new Animation(id,"body",List.of(new Keyframe(0,Transform.IDENTITY),new Keyframe(400,Transform.IDENTITY)),true);
    var cue=new Cue(UUID.randomUUID(),id,viewer,"minecraft:overworld",new Vec(0,65,0),18,42,
      CueShape.ACCEPT,0xabcdef,1,400,"minecraft:block.amethyst_block.chime",.5f,1);
    assertFalse(service.animateAt(legacy,animation,120));assertFalse(service.cue(legacy,cue));
    assertTrue(service.animateAt(viewer,animation,120));assertTrue(service.cue(viewer,cue));assertTrue(service.cue(viewer,cue));
    service.tick();
    var initial=frames(bytes.get(viewer));assertEquals(1,initial.stream().filter(f->f.operation() instanceof VisualWire.CueEvent).count());
    var timed=initial.stream().map(VisualWire.Frame::operation).filter(VisualWire.TimedAnimate.class::isInstance)
      .map(VisualWire.TimedAnimate.class::cast).findFirst().orElseThrow();
    assertEquals(880,timed.startedMillis());
    var replica=new VisualReplica();replica.reset(2);
    for(var frame:initial)assertTrue(replica.accept(frame,now.get()));
    bytes.clear();now.set(1340);service.snapshot(viewer);service.tick();
    var snapshot=frames(bytes.get(viewer));
    assertEquals(timed,snapshot.stream().map(VisualWire.Frame::operation).filter(VisualWire.TimedAnimate.class::isInstance).findFirst().orElseThrow());
    assertTrue(snapshot.stream().noneMatch(f->f.operation() instanceof VisualWire.CueEvent));
    for(var frame:snapshot)assertTrue(replica.accept(frame,now.get()));
    assertEquals(animation,replica.animations(id).get("body"));
  }
  @Test void backendTimelineUsesRelativeClockAndCueRequiresVersionFive(){
    UUID viewer=UUID.randomUUID(),id=UUID.randomUUID();
    var bytes=new ArrayList<byte[]>();var now=new AtomicLong(10_000);
    var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),now::get);
    service.negotiate(viewer,2,5);
    var relay=new BackendVisualRelay(service);
    relay.accept(viewer,"arena",new VisualWire.Define(asset()));
    relay.accept(viewer,"arena",new VisualWire.Put(instance(id,1)));
    var animation=new Animation(id,"body",List.of(new Keyframe(0,Transform.IDENTITY),new Keyframe(400,Transform.IDENTITY)),true);
    relay.acceptFrame(viewer,"arena",new VisualWire.Frame(1,2,1030,new VisualWire.TimedAnimate(animation,550)));
    var cue=new Cue(UUID.randomUUID(),id,viewer,"minecraft:overworld",new Vec(0,65,0),18,42,
      CueShape.IMPACT,0xabcdef,1,400,"minecraft:block.amethyst_block.chime",.5f,1);
    var frame=new VisualWire.Frame(1,3,1030,new VisualWire.CueEvent(cue));
    byte[] wire=VisualWire.encode(frame);
    wire[0]=4;
    assertThrows(IllegalArgumentException.class,()->VisualWire.decode(wire));
    assertThrows(IllegalArgumentException.class,()->new Cue(cue.id(),id,viewer,cue.dimension(),cue.origin(),18,42,
      CueShape.IMPACT,0xabcdef,1,400,"example:untrusted",.5f,1));
    relay.acceptFrame(viewer,"arena",frame);service.tick();
    var received=frames(bytes);
    var timed=received.stream().map(VisualWire.Frame::operation).filter(VisualWire.TimedAnimate.class::isInstance)
      .map(VisualWire.TimedAnimate.class::cast).findFirst().orElseThrow();
    assertNotEquals(id,timed.animation().instance());assertEquals(9920,timed.startedMillis());
    assertEquals(1,received.stream().filter(f->f.operation() instanceof VisualWire.CueEvent).count());
  }
  @Test void cueBatchPreservesOrderAndOlderViewersReceiveSingles(){
    UUID latest=UUID.randomUUID(),legacy=UUID.randomUUID();
    var bytes=new HashMap<UUID,List<byte[]>>();
    var service=new ServerVisuals(v->true,(v,b)->bytes.computeIfAbsent(v,k->new ArrayList<>()).add(b),()->1000);
    service.negotiate(latest,1,6);service.negotiate(legacy,2,5);
    var first=new Cue(UUID.randomUUID(),null,null,"minecraft:overworld",Vec.ZERO,1,2,CueShape.ACCEPT,0,1,400,"",0,1);
    var second=new Cue(UUID.randomUUID(),null,null,"minecraft:overworld",Vec.ZERO,1,3,CueShape.RELEASE,0,1,400,"",0,1);
    for(UUID id:List.of(latest,legacy)){assertTrue(service.cue(id,first));assertTrue(service.cue(id,second));}
    service.tick();
    var latestOperations=frames(bytes.get(latest)).stream().map(VisualWire.Frame::operation).toList();
    assertEquals(List.of(new VisualWire.Clear(),new VisualWire.CueBatch(List.of(first,second))),latestOperations);
    var legacyOperations=frames(bytes.get(legacy)).stream().map(VisualWire.Frame::operation).toList();
    assertEquals(List.of(new VisualWire.Clear(),new VisualWire.CueEvent(first),new VisualWire.CueEvent(second)),legacyOperations);
  }
  @Test void explicitCapabilityConsentCoalescingAndReconnect(){
    UUID viewer=UUID.randomUUID(),id=UUID.randomUUID();var active=new HashSet<UUID>();var bytes=new ArrayList<byte[]>();var now=new AtomicLong(1000);
    var service=new ServerVisuals(active::contains,(v,b)->bytes.add(b),now::get);service.register(asset());assertFalse(service.put(viewer,instance(id,1)));active.add(viewer);assertFalse(service.supported(viewer));service.negotiate(viewer,5);
    assertTrue(service.put(viewer,instance(id,1)));assertTrue(service.put(viewer,instance(id,2)));service.tick();
    var out=frames(bytes);assertEquals(3,out.size());assertInstanceOf(VisualWire.Clear.class,out.get(0).operation());assertInstanceOf(VisualWire.Define.class,out.get(1).operation());assertEquals(2,((VisualWire.Put)out.get(2).operation()).instance().generation());
    var replica=new VisualReplica();replica.reset(5);for(var frame:out)assertTrue(replica.accept(frame,1000));assertEquals(1,replica.instances().size());bytes.clear();
    service.remove(viewer,id);service.tick();assertEquals(1,bytes.size());assertInstanceOf(VisualWire.Remove.class,frames(bytes).getFirst().operation());assertFalse(service.put(viewer,instance(id,2)));assertTrue(service.put(viewer,instance(id,3)));
    service.disconnect(viewer);assertFalse(service.supported(viewer));service.negotiate(viewer,6);bytes.clear();service.tick();assertEquals(1,bytes.size());assertInstanceOf(VisualWire.Clear.class,frames(bytes).getFirst().operation());
  }
  @Test void childCanBeQueuedBeforeParentUpdateAndSnapshotRestoresOrder(){
    UUID viewer=UUID.randomUUID(),parent=UUID.randomUUID(),child=UUID.randomUUID();var bytes=new ArrayList<byte[]>();var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),()->1000L);service.register(asset());service.negotiate(viewer,1);service.put(viewer,instance(parent,1));
    var nested=new Instance(child,1,ID,Attachment.node("minecraft:overworld",parent,"body",Vec.ZERO),Transform.IDENTITY,List.of());assertTrue(service.put(viewer,nested));assertTrue(service.put(viewer,instance(parent,2)));service.tick();
    var replica=new VisualReplica();replica.reset(1);for(var frame:frames(bytes))assertTrue(replica.accept(frame,1000));assertEquals(2,replica.instances().size());
    service.snapshot(viewer);bytes.clear();service.tick();replica.reset(1);for(var frame:frames(bytes))assertTrue(replica.accept(frame,1000));assertEquals(2,replica.instances().size());
    service.remove(viewer,parent);bytes.clear();service.tick();for(var frame:frames(bytes))assertTrue(replica.accept(frame,1000));assertTrue(replica.instances().isEmpty());
  }
  @Test void backendRelayOwnsOnlyItsInstancesAndNamespacesIds(){
    UUID viewer=UUID.randomUUID(),network=UUID.randomUUID(),backend=UUID.randomUUID();var service=new ServerVisuals(v->true,(v,b)->{},()->1000L);service.negotiate(viewer,1);service.register(asset());service.put(viewer,instance(network,1));
    var relay=new BackendVisualRelay(service);relay.accept(viewer,"survival",new VisualWire.Put(instance(backend,1)));assertEquals(2,service.diagnostics().get("instances"));relay.clear(viewer);assertEquals(1,service.diagnostics().get("instances"));
    // Backend snapshots keep the original generation. The proxy must assign a fresh
    // generation after its scoped clear, otherwise its own tombstone rejects replay.
    relay.accept(viewer,"survival",new VisualWire.Put(instance(backend,1)));assertEquals(2,service.diagnostics().get("instances"));
    relay.accept(viewer,"survival",new VisualWire.Put(instance(backend,2)));
    relay.accept(viewer,"survival",new VisualWire.Remove(backend,1));assertEquals(2,service.diagnostics().get("instances"));
    relay.disconnect(viewer);assertEquals(1,service.diagnostics().get("instances"));
  }
  @Test void nodeDeltaUsesLessTrafficAndReconstructsAuthoritativeState(){
    UUID viewer=UUID.randomUUID(),id=UUID.randomUUID();var bytes=new ArrayList<byte[]>();var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),()->1000L);service.register(asset());service.negotiate(viewer,3);service.put(viewer,instance(id,1));service.tick();
    var replica=new VisualReplica();replica.reset(3);for(var frame:frames(bytes))assertTrue(replica.accept(frame,1000));bytes.clear();
    var node=new Node("body",true,new Transform(new Vec(0,.2,0),Rotation.IDENTITY,Vec.ONE),0,0,List.of(),false);
    var next=new Instance(id,1,ID,instance(id,1).attachment(),Transform.IDENTITY,List.of(node));service.put(viewer,next);service.tick();
    assertEquals(1,bytes.size());assertInstanceOf(VisualWire.Nodes.class,frames(bytes).getFirst().operation());assertTrue(replica.accept(frames(bytes).getFirst(),1001));assertEquals(next,replica.instances().get(id));
    assertTrue(bytes.getFirst().length<Wire.encode(new Wire.VisualData(VisualWire.encode(new VisualWire.Frame(3,4,1000,new VisualWire.Put(next))))).length);
  }

  @Test void equipmentSocketsRequireV4AndLegacyAttachmentsKeepTheirWireVersion() {
    UUID viewer=UUID.randomUUID(), actor=UUID.randomUUID();
    var bytes=new ArrayList<byte[]>();
    var service=new ServerVisuals(v->true,(v,b)->bytes.add(b),()->1000L);
    service.register(asset());
    service.negotiate(viewer,1,3);
    var hand=new Instance(UUID.randomUUID(),1,ID,Attachment.entity("minecraft:overworld",actor,Bone.RIGHT_HAND,Vec.ZERO),
        Transform.IDENTITY,List.of());
    assertFalse(service.put(viewer,hand));
    assertTrue(service.put(viewer,instance(UUID.randomUUID(),1)));
    service.negotiate(viewer,1,4);
    assertTrue(service.put(viewer,hand));
    service.tick();
    var payloads=bytes.stream().map(b->((Wire.VisualData)Wire.decode(b)).payload()).toList();
    assertEquals(1,payloads.stream().filter(p->p[0]==4).count());
    byte[] socket=payloads.stream().filter(p->p[0]==4).findFirst().orElseThrow();
    assertEquals(hand,assertInstanceOf(VisualWire.Put.class,VisualWire.decode(socket).operation()).instance());
    socket[0]=3;
    assertThrows(IllegalArgumentException.class,()->VisualWire.decode(socket));
  }

}
