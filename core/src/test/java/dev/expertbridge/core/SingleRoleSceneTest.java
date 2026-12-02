package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real service/codec admission regression: single roles use the genuine Scene lifecycle.
 * Offline asset/control replies below are simulated protocol inputs, not a native renderer verdict. */
class SingleRoleSceneTest {
 static final ActionId OWNER=new ActionId("demo:waiting"), CLIP=new ActionId("demo:clip");
 static final Layer LAYER=new Layer("waiting",150,Blend.REPLACE_REST,1,Map.of(),0,0);
 static final Playback HOLD=new Playback(Loop.HOLD,1,1,0,false,Clock.SERVER_TICKS);
 static final class F implements AutoCloseable {
  final UUID actor=UUID.randomUUID(), other=UUID.randomUUID(), observer=UUID.randomUUID();
  final AtomicLong now=new AtomicLong(1000);
  final Map<UUID,Binding> viewers=new HashMap<>();
  final Map<UUID,List<Message>> packets=new HashMap<>();
  final List<ActorControlWire.Message> controlPackets=new ArrayList<>();
  boolean alive=true,avatarReady=true;
  final ServerAnimations service=new ServerAnimations(now::get,(id,bytes)->{
   var data=(Wire.AnimationData)Wire.decode(bytes);
   packets.computeIfAbsent(id,k->new ArrayList<>()).add(AnimationWire.decode(data.bytes()));
  },id->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){
   public boolean alive(){return alive;}public Map<UUID,Binding> viewers(){return viewers;}
  }),"demo"::equals,e->{throw new AssertionError(e);});
  final Owner owner=service.owner("demo");
  final Target target=owner.track(actor);
  final ServerActorControl controls=new ServerActorControl(id->true,(id,bytes)->controlPackets.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(bytes)).payload())),now::get,service::ownsControl);
  F(){viewers.put(actor,new Binding("minecraft:overworld",1,actor));owner.registerClip(new Clip(CLIP,Animations.HUMANOID,1000,List.of(new Track("head",Interpolation.STEP,List.of(new Key(0,Transform.rotate(Quaternion.IDENTITY)))))));}
  void negotiate(UUID p,int schema){service.negotiate(p,11,schema);controls.negotiate(p,11,ActorControl.VERSION);}
  void tick(){now.addAndGet(50);service.tick();}
  List<Message> packets(UUID p){return packets.getOrDefault(p,List.of());}
  String chunk(UUID p){return packets(p).stream().filter(Chunk.class::isInstance).map(Chunk.class::cast).reduce((a,b)->b).orElseThrow().hash();}
  PlayGroup group(UUID p){return packets(p).stream().filter(PlayGroup.class::isInstance).map(PlayGroup.class::cast).reduce((a,b)->b).orElseThrow();}
  boolean hasGroup(UUID p){return packets(p).stream().anyMatch(PlayGroup.class::isInstance);}
  Scene start(Set<UUID> required){return owner.playScene(List.of(new Role("role0",target,LAYER,CLIP,HOLD)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(actor),required);}
  ActorControl.Reference reference(Scene scene){return new ActorControl.Reference(target.id(),target.generation(),scene.roles().get("role0").id());}
  ActorControl.Trajectory trajectory(Scene scene){return new ActorControl.Trajectory(reference(scene),new ActorControl.Origin("minecraft:overworld",0,64,0,30),ActorControl.RootMode.SERVER_FOLLOW);}
  public void close(){owner.close();service.shutdown();}
 }
 @Test void cardinalityConsentAndNegotiationRemainFailClosed(){try(var f=new F()){
  assertThrows(IllegalArgumentException.class,()->f.start(Set.of(f.actor)));
  f.negotiate(f.actor,Animations.SCHEMA);
  assertThrows(IllegalArgumentException.class,()->f.owner.playScene(List.of(),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(f.actor),Set.of(f.actor)));
  var role=new Role("role0",f.target,LAYER,CLIP,HOLD);
  assertThrows(IllegalArgumentException.class,()->f.owner.playScene(Collections.nCopies(9,role),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(f.actor),Set.of(f.actor)));
  assertThrows(IllegalArgumentException.class,()->f.owner.playScene(List.of(role),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(),Set.of(f.actor)));
  assertThrows(IllegalArgumentException.class,()->f.start(Set.of(f.actor,f.observer)));
  assertEquals(0L,f.service.diagnostics().get("layers"));
 }}
 @Test void pausedSingleRoleRequiresExactClipReplyThenExactControlReply(){try(var f=new F()){
  f.negotiate(f.actor,Animations.SCHEMA);var scene=f.start(Set.of(f.actor));var playing=scene.roles().get("role0");playing.pause();
  assertEquals(SceneState.PREPARING,scene.state());f.tick();assertFalse(f.hasGroup(f.actor));
  assertThrows(IllegalStateException.class,()->f.controls.start(f.actor,OWNER,scene.id(),f.trajectory(scene),10000));
  f.service.assetReady(f.actor,"0".repeat(64));f.tick();assertEquals(SceneState.PREPARING,scene.state());
  f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();assertEquals(SceneState.RUNNING,scene.state());
  Play play=f.group(f.actor).roles().getFirst();assertEquals(1,f.group(f.actor).roles().size());assertTrue(play.paused());assertEquals(0,play.position());assertEquals(playing.id(),play.source());
  assertEquals(f.group(f.actor),AnimationWire.decode(AnimationWire.encode(f.group(f.actor))));
  UUID token=f.controls.start(f.actor,OWNER,scene.id(),f.trajectory(scene),10000);assertFalse(f.controls.ready(f.actor,token));
  var set=(ActorControlWire.Set)f.controlPackets.getLast();
  f.controls.acknowledge(f.actor,new ActorControlWire.Ready(set.epoch()+1,set.sequence(),token,scene.id()));assertFalse(f.controls.ready(f.actor,token));
  f.controls.acknowledge(f.actor,new ActorControlWire.Ready(set.epoch(),set.sequence()+1,token,scene.id()));assertFalse(f.controls.ready(f.actor,token));
  f.controls.acknowledge(f.actor,new ActorControlWire.Ready(set.epoch(),set.sequence(),UUID.randomUUID(),scene.id()));assertFalse(f.controls.ready(f.actor,token));
  f.controls.acknowledge(f.actor,new ActorControlWire.Ready(set.epoch(),set.sequence(),token,UUID.randomUUID()));assertFalse(f.controls.ready(f.actor,token));
  var reply=new ActorControlWire.Ready(set.epoch(),set.sequence(),token,scene.id());
  f.controls.acknowledge(f.actor,(ActorControlWire.Ready)ActorControlWire.decode(ActorControlWire.encode(reply)));assertTrue(f.controls.ready(f.actor,token));
  playing.resume();f.tick();assertFalse(((Play)f.packets(f.actor).stream().filter(Play.class::isInstance).reduce((a,b)->b).orElseThrow()).paused());
  scene.close();f.controls.tick();assertFalse(scene.active());assertFalse(playing.active());assertFalse(f.controls.ready(f.actor,token));assertEquals(0L,f.service.diagnostics().get("layers"));
 }}
 @Test void oneRecipientRoleStillRequiresBothViewersForDelayedJoin(){try(var f=new F()){
  f.negotiate(f.actor,Animations.SCHEMA);f.negotiate(f.other,Animations.SCHEMA);f.viewers.put(f.other,new Binding("minecraft:overworld",1,f.actor));
  var scene=f.start(Set.of(f.actor,f.other));scene.roles().get("role0").pause();f.tick();f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();
  assertEquals(SceneState.PREPARING,scene.state());assertFalse(f.hasGroup(f.actor));assertFalse(f.hasGroup(f.other));
  f.service.assetReady(f.other,f.chunk(f.other));f.tick();assertEquals(SceneState.RUNNING,scene.state());assertEquals(1,f.group(f.actor).roles().size());assertEquals(1,f.group(f.other).roles().size());
  assertEquals(f.group(f.actor).roles().getFirst().source(),f.group(f.other).roles().getFirst().source());
 }}
 @Test void prepareStopAndMissingClipTimeoutDoNotCreateDelivery(){
  try(var f=new F()){f.negotiate(f.actor,Animations.SCHEMA);var s=f.start(Set.of(f.actor));s.roles().get("role0").pause();f.tick();s.close();f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();assertFalse(s.active());assertFalse(f.hasGroup(f.actor));assertEquals(0L,f.service.diagnostics().get("layers"));}
  try(var f=new F()){f.negotiate(f.actor,Animations.SCHEMA);var s=f.start(Set.of(f.actor));f.tick();f.now.addAndGet(5001);f.tick();assertEquals(SceneState.VIEWER_TIMEOUT,s.state());assertFalse(f.hasGroup(f.actor));assertEquals(0L,f.service.diagnostics().get("layers"));}
 }
 @Test void lateUntrackedAndRetrackingObserverNeverGatesRequiredActor(){try(var f=new F()){
  f.negotiate(f.actor,Animations.SCHEMA);var s=f.start(Set.of(f.actor));s.roles().get("role0").pause();f.tick();f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();
  f.negotiate(f.observer,Animations.SCHEMA);f.tick();assertTrue(f.packets(f.observer).stream().noneMatch(m->m instanceof Chunk||m instanceof PlayGroup));
  f.viewers.put(f.observer,new Binding("minecraft:overworld",1,f.actor));f.tick();assertFalse(f.hasGroup(f.observer));assertEquals(SceneState.RUNNING,s.state());
  f.service.assetReady(f.observer,f.chunk(f.observer));f.tick();var first=f.group(f.observer).roles().getFirst();assertEquals(s.roles().get("role0").id(),first.source());
  f.viewers.remove(f.observer);f.tick();assertTrue(f.packets(f.observer).stream().anyMatch(m->m instanceof Stop stop&&stop.session().equals(first.session())));
  f.viewers.put(f.observer,new Binding("minecraft:overworld",1,f.actor));f.tick();var next=f.group(f.observer).roles().getFirst();assertNotEquals(first.session(),next.session());assertEquals(first.source(),next.source());
  f.alive=false;f.tick();assertFalse(s.active());assertEquals(0L,f.service.diagnostics().get("layers"));
 }}
 @Test void oldAndCurrentWireSchemasAlreadySupportOneRole(){for(int schema=Animations.MIN_SCHEMA;schema<=Animations.SCHEMA;schema++)try(var f=new F()){
  f.negotiate(f.actor,schema);var s=f.start(Set.of(f.actor));f.tick();f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();assertEquals(SceneState.RUNNING,s.state());assertEquals(1,f.group(f.actor).roles().size());
 }}
 @Test void oneStreamStillRequiresPublishedFrameAndUsesExistingSceneWire(){try(var f=new F()){
  f.negotiate(f.actor,Animations.SCHEMA);var s=f.owner.playScene(List.of(),List.of(new StreamRole("only",f.target,LAYER)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(f.actor),Set.of(f.actor));
  f.tick();assertEquals(SceneState.PREPARING,s.state());assertTrue(s.streams().get("only").publish(PoseFrame.full(1,Map.of("head",Transform.rotate(Quaternion.IDENTITY)))));f.tick();assertEquals(SceneState.RUNNING,s.state());
  var part=(ScenePart)f.packets(f.actor).stream().filter(ScenePart.class::isInstance).findFirst().orElseThrow();var decoded=AnimationWire.decodeScene(part.data());assertEquals(1,decoded.roles().size());assertInstanceOf(Pose.class,decoded.roles().getFirst());
 }}
 @Test void twoRolesStillWaitForRequiredAssetsAndStopTogether(){try(var f=new F()){
  f.negotiate(f.actor,Animations.SCHEMA);var second=f.owner.track(f.other);var s=f.owner.playScene(List.of(new Role("first",f.target,LAYER,CLIP,HOLD),new Role("second",second,LAYER,CLIP,HOLD)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(f.actor,f.other),Set.of(f.actor));
  f.tick();assertEquals(SceneState.PREPARING,s.state());f.service.assetReady(f.actor,f.chunk(f.actor));f.tick();assertEquals(SceneState.RUNNING,s.state());assertEquals(2,f.group(f.actor).roles().size());second.close();assertFalse(s.active());assertTrue(s.roles().values().stream().noneMatch(Playing::active));
 }}
}
