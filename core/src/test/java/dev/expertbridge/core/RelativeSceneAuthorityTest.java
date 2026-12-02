package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import java.util.*;
public final class RelativeSceneAuthorityTest {
 static int checks; static void ok(boolean b,String label){checks++;if(!b)throw new AssertionError(label);}
 static final class F implements AutoCloseable {
  UUID viewer=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();long now=1000;Runnable onClock;
  record Pending(byte[] bytes,java.util.function.LongConsumer done,java.util.function.Consumer<String> failed){}
  List<Pending> pending=new ArrayList<>();
  void drain(){var batch=List.copyOf(pending);pending.clear();for(var item:batch){messages.add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(item.bytes())).bytes()));item.done().accept(now);}}
  void assetResponses(){for(var message:List.copyOf(messages))if(message instanceof Chunk c)service.assetReady(viewer,c.hash());}
  void pendingGroup(){for(int i=0;i<10;i++){tick();if(pending.stream().anyMatch(p->AnimationWire.decode(((Wire.AnimationData)Wire.decode(p.bytes())).bytes()) instanceof PlayGroup))return;drain();assetResponses();}throw new AssertionError("no queued actual PlayGroup");}
  Map<UUID,Binding> audience=new HashMap<>(); List<Message> messages=new ArrayList<>();
  ServerAnimations service=new ServerAnimations(()->{Runnable r=onClock;onClock=null;if(r!=null)r.run();return now;},(v,bytes)->messages.add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(bytes)).bytes())),id->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){public boolean alive(){return true;}public Map<UUID,Binding> viewers(){var map=new HashMap<UUID,Binding>();audience.forEach((v,b)->map.put(v,new Binding(b.world(),b.entityId(),id)));return map;}}),"demo"::equals,e->{throw new AssertionError(e);});
  Owner owner=service.owner("demo");Target ta=owner.track(a),tb=owner.track(b);ActionId clip=new ActionId("demo:clip");
  F(){this(false);} F(boolean delayed){if(delayed)service.configureProtectedDispatch(new ProtectedDispatch(){public boolean submit(UUID v,byte[] bytes,java.util.function.LongConsumer done,java.util.function.Consumer<String> failed){pending.add(new Pending(bytes.clone(),done,failed));return true;}public Retirement captureRetirement(UUID v,long epoch){return reason->{};}});audience.put(viewer,new Binding("minecraft:overworld",1,a));service.negotiate(viewer,11,Animations.SCHEMA);owner.registerClip(new Clip(clip,Animations.HUMANOID,1000,List.of(new Track("head",Interpolation.STEP,List.of(new Key(0,Transform.rotate(Quaternion.IDENTITY)))))));}
  Scene start(Clock clock){var layer=new Layer("pair",150,Blend.REPLACE_REST,1,Map.of(),0,0);var playback=new Playback(Loop.HOLD,1,1,0,false,clock);return owner.playScene(List.of(new Role("a",ta,layer,clip,playback),new Role("b",tb,layer,clip,playback)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a,b),Set.of(viewer));}
  void tick(){now+=50;service.tick();} void ready(){tick();var chunks=messages.stream().filter(Chunk.class::isInstance).map(Chunk.class::cast).toList();ok(!chunks.isEmpty(),"actual resource delivery");for(var c:chunks)service.assetReady(viewer,c.hash());tick();}
  RelativePresentationSources refs(Scene s){return new RelativePresentationSources(s.id(),new ActorControl.Reference(ta.id(),ta.generation(),s.roles().get("a").id()),new ActorControl.Reference(tb.id(),tb.generation(),s.roles().get("b").id()));}
  boolean get(Scene s){return service.ownsRelativePair(viewer,new ActionId("demo:different-action-same-namespace"),a,b,refs(s));}  public void close(){owner.close();service.shutdown();}
 }
 public static void main(String[] args){
  try(var f=new F()){
   var scene=f.start(Clock.SERVER_TICKS);ok(!f.get(scene),"preparing denied");f.ready();ok(f.get(scene),"actual RUNNING namespace-owned delivered pair accepted");var refs=f.refs(scene);
   ok(!f.service.ownsRelativePair(f.viewer,new ActionId("other:peer"),f.a,f.b,refs),"wrong namespace");
   ok(!f.service.ownsRelativePair(UUID.randomUUID(),new ActionId("demo:peer"),f.a,f.b,refs),"undelivered viewer");
   ok(!f.service.ownsRelativePair(f.viewer,new ActionId("demo:peer"),f.b,f.a,refs),"wrong role actor");
   ok(!f.service.ownsRelativePair(f.viewer,new ActionId("demo:peer"),f.a,f.b,new RelativePresentationSources(UUID.randomUUID(),refs.leader(),refs.follower())),"opaque interaction id cannot replace animation scene");
   ok(!f.service.ownsRelativePair(f.viewer,new ActionId("demo:peer"),f.a,f.b,new RelativePresentationSources(scene.id(),new ActorControl.Reference(refs.leader().target(),refs.leader().generation()+1,refs.leader().animationSession()),refs.follower())),"wrong generation");
   ok(!f.service.ownsRelativePair(f.viewer,new ActionId("demo:peer"),f.a,f.b,new RelativePresentationSources(scene.id(),new ActorControl.Reference(refs.leader().target(),refs.leader().generation(),UUID.randomUUID()),refs.follower())),"wrong raw source");
   scene.roles().get("a").close();ok(!f.get(scene),"removed member denied");
  }
  try(var f=new F(true)){var s=f.start(Clock.SERVER_TICKS);f.pendingGroup();ok(!f.get(s),"queue admission is not viewer delivery");f.drain();ok(f.get(s),"delivered group accepted");f.service.disconnect(f.viewer);ok(!f.get(s),"disconnect revoked");}
  try(var f=new F(true)){var s=f.start(Clock.SERVER_TICKS);f.pendingGroup();s.close();f.drain();ok(!f.get(s),"late dispatch after stop cannot revive");}
  System.out.println("PASS "+checks+" actual server association checks; not a client or native test");
 }
}