package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** Actual services/codec/delivery state; protocol Ready is injected, not a native/frame ACK. */
class InitialSourceAnimationAdmissionTest {
 static final ActionId OWNER=new ActionId("test:avatar"), CLIP=new ActionId("test:entry");
 static class F implements AutoCloseable {
  final UUID viewer=UUID.randomUUID(),actor=UUID.randomUUID();final AtomicLong now=new AtomicLong(1000);
  boolean failReveal;
  final List<AnimationWire.Message> animationPackets=new ArrayList<>();final List<AvatarWire.Message> avatarPackets=new ArrayList<>();
  final ServerAnimations animations=new ServerAnimations(now::get,(v,b)->animationPackets.add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(b)).bytes())),id->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){public boolean alive(){return true;}public Map<UUID,Animations.Binding> viewers(){return Map.of(viewer,new Animations.Binding("minecraft:overworld",1,actor));}}),"test"::equals,e->{throw new AssertionError(e);});
  final ServerAvatars avatars=new ServerAvatars(v->true,(v,b)->{var m=AvatarWire.decode(((Wire.AvatarData)Wire.decode(b)).payload());if(failReveal&&m instanceof AvatarWire.GatedBind g&&g.source()!=null)throw new IllegalStateException("injected reveal send failure");avatarPackets.add(m);},now::get,new ServerAvatars.SourceAuthority(){public boolean owns(UUID v,ActionId o,UUID a,ActorControl.Reference r){return animations.ownsTimeline(v,o,a,r);}public boolean ownsStream(UUID v,ActionId o,UUID a,ActorControl.Reference r){return animations.ownsStream(v,o,a,r);}public boolean ownsAvatarStream(UUID v,ActionId o,UUID a,ActorControl.Reference r){return animations.ownsAvatarStream(v,o,a,r);}});
  final Owner owner=animations.owner("test");final Target target=owner.track(actor);Scene scene;Avatars.Binding binding;
  final Avatars.Placement placement=new Avatars.Placement("minecraft:overworld",0,64,0,0,.9375f);
  F(){animations.avatarAdmission(avatars::admitsRig);animations.negotiate(viewer,7,Animations.SCHEMA);negotiate(7);owner.registerRig(AvatarRigSchema.rig());owner.registerClip(new Clip(CLIP,AvatarRigSchema.rig(),1000,List.of(),List.of(),List.of(new ScalarTrack("bone.head.rx",ScalarUnit.DEGREES,CurveInterpolation.LINEAR,List.of(new ScalarKey(0,0),new ScalarKey(1000,30)))),0,1000));binding=bind("first");}
  void negotiate(long epoch){avatars.negotiate(viewer,epoch,new Avatars.Support(Avatars.VERSION,EnumSet.allOf(Avatars.Capability.class)));avatars.offerInitialSource(viewer,epoch);avatars.initialSourceFeatures(viewer,epoch);}
  Avatars.Binding bind(String name){String hash=avatars.registerProfile(OWNER,new Avatars.Profile(name,Avatars.Mode.REPLACE,Set.of(),List.of(),new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1)));return avatars.bindDormant(viewer,actor,OWNER,hash,10000,placement);}
  void tick(){now.addAndGet(50);animations.tick();for(var m:List.copyOf(animationPackets))if(m instanceof AnimationWire.Chunk c)animations.assetReady(viewer,c.hash());}
  void start(){assertFalse(avatars.admitsRig("test",actor,viewer));avatars.ready(viewer,new AvatarWire.Ready(7,binding));scene=owner.playScene(List.of(new Role("actor",target,new Layer("entry",150,Blend.REPLACE_REST,1,Map.of(),0,0),CLIP,new Playback(Loop.HOLD,1,1,0,false,Clock.SERVER_TICKS))),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(actor),Set.of(viewer));for(int i=0;i<8&&!owns();i++)tick();assertEquals(SceneState.RUNNING,scene.state());assertTrue(owns(),"actual committed delivery before reveal");}
  ActorControl.Reference ref(){return new ActorControl.Reference(target.id(),target.generation(),scene.roles().get("actor").id());}
  boolean owns(){return animations.ownsTimeline(viewer,OWNER,actor,ref());}
  Avatars.Binding reveal(){assertTrue(avatars.revealInitialSource(viewer,binding.token(),ref()));return avatarPackets.stream().filter(AvatarWire.GatedBind.class::isInstance).map(AvatarWire.GatedBind.class::cast).reduce((a,b)->b).orElseThrow().binding();}
  public void close(){owner.close();animations.shutdown();avatars.disconnect(viewer);}
 }
 @Test void delayedRevealRevisionAckMustNotWithdrawInstalledRigOrDeliveredSource(){try(F f=new F()){f.start();var next=f.reveal();assertEquals(2,next.revision());assertFalse(f.avatars.bindingReady(f.viewer,next.token()));int stops=(int)f.animationPackets.stream().filter(AnimationWire.Stop.class::isInstance).count();for(int i=0;i<6;i++){f.tick();assertTrue(f.avatars.admitsRig("test",f.actor,f.viewer));assertTrue(f.owns(),"reveal wait must not revoke the source required by the gate");assertFalse(f.avatars.bindingReady(f.viewer,next.token()));}assertEquals(stops,f.animationPackets.stream().filter(AnimationWire.Stop.class::isInstance).count());f.avatars.ready(f.viewer,new AvatarWire.Ready(7,f.binding));f.avatars.ready(f.viewer,new AvatarWire.Ready(6,next));assertFalse(f.avatars.bindingReady(f.viewer,next.token()));assertTrue(f.avatars.revealInitialSource(f.viewer,next.token(),f.ref()));f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));assertTrue(f.avatars.bindingReady(f.viewer,next.token()));f.tick();assertTrue(f.owns());}}
 @Test void abortAndFreshProfileNeverInheritInstalledRig(){try(F f=new F()){f.start();var next=f.reveal();f.avatars.unbind(f.viewer,next.token());f.tick();assertFalse(f.owns());assertFalse(f.avatars.admitsRig("test",f.actor,f.viewer));var fresh=f.bind("different");f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));assertFalse(f.avatars.bindingReady(f.viewer,fresh.token()));assertFalse(f.avatars.admitsRig("test",f.actor,f.viewer));assertFalse(f.avatars.revealInitialSource(f.viewer,fresh.token(),f.ref()));}}
 @Test void disconnectAndEpochChangeRejectLateReady(){for(boolean disconnect:new boolean[]{true,false})try(F f=new F()){f.start();var next=f.reveal();if(disconnect){f.avatars.disconnect(f.viewer);f.animations.disconnect(f.viewer);}else f.negotiate(8);f.tick();f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));assertFalse(f.avatars.admitsRig("test",f.actor,f.viewer));assertFalse(f.avatars.bindingReady(f.viewer,next.token()));assertFalse(f.owns());assertFalse(f.avatars.revealInitialSource(f.viewer,next.token(),f.ref()));}}
 @Test void sourceAbortCannotBeRevivedByLateRevisionAck(){try(F f=new F()){f.start();var next=f.reveal();f.scene.close();f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));f.tick();assertFalse(f.owns());assertFalse(f.avatars.revealInitialSource(f.viewer,next.token(),f.ref()));}}
 @Test void failedRevealSendRetiresBindingAndSource(){try(F f=new F()){f.start();f.failReveal=true;assertThrows(IllegalStateException.class,f::reveal);f.tick();assertFalse(f.avatars.admitsRig("test",f.actor,f.viewer));assertFalse(f.owns());assertFalse(f.avatars.bindingReady(f.viewer,f.binding.token()));}}

 @Test void streamedFirstPoseNeedsNegotiationRealDeliveryAndLiveOwnership(){try(F f=new F()){
  f.avatars.ready(f.viewer,new AvatarWire.Ready(7,f.binding));var layer=new Layer("stream_entry",150,Blend.REPLACE_REST,1,Map.of(),0,0);
  f.scene=f.owner.playScene(List.of(),List.of(new StreamRole("actor",f.target,layer,AvatarRigSchema.rig())),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(f.actor),Set.of(f.viewer));
  var stream=f.scene.streams().get("actor");var ref=new ActorControl.Reference(f.target.id(),f.target.generation(),stream.id());
  assertFalse(f.avatars.revealInitialStreamSource(f.viewer,f.binding.token(),ref));
  var pose=new ScalarPose(Map.of("bone.head.rx",new ScalarValue(ScalarUnit.DEGREES,20,CurveInterpolation.LINEAR)));
  assertTrue(stream.publish(PoseFrame.full(1,Map.of(),pose)));for(int i=0;i<8&&!f.animations.ownsAvatarStream(f.viewer,OWNER,f.actor,ref);i++)f.tick();
  assertTrue(f.animations.ownsAvatarStream(f.viewer,OWNER,f.actor,ref));assertFalse(f.avatars.revealInitialSource(f.viewer,f.binding.token(),ref),"legacy reveal must not silently admit an unsupported stream");
  f.avatars.offerInitialStream(f.viewer,7);f.avatars.consumeInitialStreamFeatures(f.viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.INITIAL_STREAM_ACK_VERSION,Set.of())));
  assertTrue(f.avatars.revealInitialStreamSource(f.viewer,f.binding.token(),ref));
  var next=f.avatarPackets.stream().filter(AvatarWire.GatedBind.class::isInstance).map(AvatarWire.GatedBind.class::cast).reduce((a,b)->b).orElseThrow().binding();
  f.avatars.ready(f.viewer,new AvatarWire.Ready(7,next));assertTrue(f.avatars.bindingReady(f.viewer,next.token()));stream.close();assertFalse(f.animations.ownsAvatarStream(f.viewer,OWNER,f.actor,ref));assertFalse(f.avatars.revealInitialStreamSource(f.viewer,next.token(),ref));
 }}

}
