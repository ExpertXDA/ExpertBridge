package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualProtocolTest {
  private static final ActionId ID=new ActionId("example:ribbon");
  private static Asset asset(){return new Asset(ID,List.of(new Part("cloth","",Bone.TORSO,Kind.RIBBON,Transform.IDENTITY,List.of(new Model("minecraft:paper",1,Vec.ZERO)),12,View.CAMERA_SAFE,.2f,.1f)));}
  private static Instance instance(UUID id,long gen){return new Instance(id,gen,ID,Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of(new Node("cloth",true,Transform.IDENTITY,0,0,List.of(Attachment.world("minecraft:overworld",new Vec(0,0,4))),false)));}
  @Test void allOperationsRoundTripAndRejectTruncation(){
    UUID id=UUID.randomUUID();
    var animation = new Animation(id, "cloth", List.of(new Keyframe(0, Transform.IDENTITY),
            new Keyframe(500, Transform.IDENTITY)), false);
    var operations=List.of(new VisualWire.Define(asset()),new VisualWire.Put(instance(id,1)),new VisualWire.Remove(id,1),new VisualWire.Clear(),new VisualWire.Heartbeat(),new VisualWire.Nodes(id,1,List.of(),List.of("cloth")),new VisualWire.Animate(animation),
            new VisualWire.TimedTrackTemplate(0, new VisualWire.TimedAnimate(animation, 11)),
            new VisualWire.TimedTrackReference(0, id, 11));
    for(var operation:operations){var f=new VisualWire.Frame(7,2,100,operation);byte[] encoded=VisualWire.encode(f);assertEquals(f,VisualWire.decode(encoded));for(int n=0;n<encoded.length;n++){byte[] cut=Arrays.copyOf(encoded,n);assertThrows(IllegalArgumentException.class,()->VisualWire.decode(cut));}byte[] trailing=Arrays.copyOf(encoded,encoded.length+1);assertThrows(IllegalArgumentException.class,()->VisualWire.decode(trailing));}
  }

  @Test void sharedTimedTracksPreserveClocksAfterRejectedBatchAndSnapshot() {
    var first = UUID.randomUUID();
    var second = UUID.randomUUID();
    var viewer = UUID.randomUUID();
    var keyframes = List.of(new Keyframe(0, Transform.IDENTITY), new Keyframe(500, Transform.IDENTITY));
    for (int version : List.of(Visuals.TIMED_TRACK_TEMPLATE_VERSION - 1, Visuals.TIMED_TRACK_TEMPLATE_VERSION)) {
      var callbacks = new ArrayDeque<Runnable>();
      var packets = new ArrayList<byte[]>();
      var rejectedTrack = new java.util.concurrent.atomic.AtomicBoolean();
      var server = new ServerVisuals(id -> true, (id, bytes) -> fail("Protected batch bypassed"), () -> 1000L);
      server.protectedDispatch((id, bytes, dispatched, failed) -> {
        var frames = ((Wire.VisualBatch) Wire.decode(bytes)).frames();
        if (!rejectedTrack.get() && frames.stream().map(VisualWire::decode).map(VisualWire.Frame::operation)
                .anyMatch(op -> op instanceof VisualWire.TimedAnimate || op instanceof VisualWire.TimedTrackTemplate)) {
          rejectedTrack.set(true);
          return false;
        }
        callbacks.add(() -> {
          packets.add(bytes);
          dispatched.accept(1000L);
        });
        return true;
      });
      server.register(asset());
      server.negotiate(viewer, 1, version);
      assertTrue(server.put(viewer, instance(first, 1)));
      assertTrue(server.put(viewer, instance(second, 1)));
      assertTrue(server.animateAt(viewer, new Animation(first, "cloth", keyframes, true), 10));
      assertTrue(server.animateAt(viewer, new Animation(second, "cloth", keyframes, true), 20));
      var replica = new VisualReplica();
      replica.reset(1);
      for (int replay = 0; replay < 2; replay++) {
        if (replay != 0) server.snapshot(viewer);
        var starts = new HashMap<UUID, Long>();
        var tracksOnWire = new ArrayList<Class<?>>();
        for (int tick = 0; tick < 5; tick++) {
          server.tick();
          if (callbacks.isEmpty()) continue;
          callbacks.remove().run();
          var batch = (Wire.VisualBatch) Wire.decode(packets.removeFirst());
          for (byte[] bytes : batch.frames()) {
            var frame = VisualWire.decode(bytes);
            if (replica.resolveTimedTrack(frame.operation()) instanceof VisualWire.TimedAnimate timed) {
              starts.put(timed.animation().instance(), timed.startedMillis());
              tracksOnWire.add(frame.operation().getClass());
            }
            assertTrue(replica.accept(frame, 1000L));
          }
        }
        assertEquals(Map.of(first, 990L, second, 980L), starts);
        assertEquals(keyframes, replica.animation(first, "cloth").frames());
        assertEquals(keyframes, replica.animation(second, "cloth").frames());
        if (version == Visuals.TIMED_TRACK_TEMPLATE_VERSION)
          assertEquals(List.of(VisualWire.TimedTrackTemplate.class, VisualWire.TimedTrackReference.class), tracksOnWire);
        else assertEquals(List.of(VisualWire.TimedAnimate.class, VisualWire.TimedAnimate.class), tracksOnWire);
      }
      assertTrue(rejectedTrack.get());
    }
  }
  @Test void epochSequenceGapSnapshotAndTombstones(){
    var r=new VisualReplica();r.reset(7);UUID id=UUID.randomUUID();
    assertTrue(r.accept(new VisualWire.Frame(7,0,0,new VisualWire.Clear()),1));
    assertTrue(r.accept(new VisualWire.Frame(7,1,0,new VisualWire.Define(asset())),2));
    assertTrue(r.accept(new VisualWire.Frame(7,2,0,new VisualWire.Put(instance(id,1))),3));assertEquals(1,r.instances().size());
    assertTrue(r.accept(new VisualWire.Frame(6,99,0,new VisualWire.Clear()),4));assertEquals(1,r.instances().size());
    assertTrue(r.accept(new VisualWire.Frame(7,3,0,new VisualWire.Remove(id,1)),5));
    assertTrue(r.accept(new VisualWire.Frame(7,4,0,new VisualWire.Put(instance(id,1))),6));assertTrue(r.instances().isEmpty());
    assertTrue(r.accept(new VisualWire.Frame(7,5,0,new VisualWire.Put(instance(id,2))),7));assertEquals(1,r.instances().size());
    assertFalse(r.accept(new VisualWire.Frame(7,7,0,new VisualWire.Heartbeat()),8));assertTrue(r.instances().isEmpty());
    assertTrue(r.accept(new VisualWire.Frame(7,9,0,new VisualWire.Clear()),9));assertTrue(r.synchronizedState());
  }
  @Test void unknownAssetsAndParentCyclesRequestSnapshot(){
    var r=new VisualReplica();r.reset(1);r.accept(new VisualWire.Frame(1,0,0,new VisualWire.Clear()),1);
    assertFalse(r.accept(new VisualWire.Frame(1,1,0,new VisualWire.Put(instance(UUID.randomUUID(),1))),2));
    assertThrows(IllegalArgumentException.class,()->new Transform(Vec.ZERO,Rotation.IDENTITY,new Vec(0,1,1)));
    assertThrows(IllegalArgumentException.class,()->new Model("https://bad.example/test",1,Vec.ZERO));
    assertThrows(IllegalArgumentException.class,()->new Vec(Double.NaN,0,0));
  }
}
