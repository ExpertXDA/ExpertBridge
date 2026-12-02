package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static dev.expertbridge.core.AnimationAdmissionPressureTest.*;
import static org.junit.jupiter.api.Assertions.*;
/** Real codec/service/accepted-transport tests, without sockets or a native client. */
class Binary32StreamAdmissionTest {
 static ScalarPose raw(float value){var values=new HashMap<String,Binary32Value>();for(String bone:AvatarRigSchema.BONES)for(String c:AvatarRigSchema.CHANNELS){String t="bone."+bone+"."+c;values.put(t,new Binary32Value(AvatarRigSchema.unit(t),Float.floatToRawIntBits(value),CurveInterpolation.LINEAR));}return new ScalarPose(Map.of(),values);}
 static ScalarPose ordinary(){return new ScalarPose(Map.of("bone.root.height",new ScalarValue(ScalarUnit.PIXELS,1,CurveInterpolation.LINEAR)));}
 static class Harness {
  final AtomicLong now=new AtomicLong(1000);final UUID viewer=UUID.randomUUID();
  final Map<UUID,Map<UUID,Binding>> viewers=new HashMap<>();final List<Message> sent=new ArrayList<>();final Map<UUID,List<Message>> sentByViewer=new HashMap<>();final List<Stop> stops=new ArrayList<>();
  boolean failStops,failPoses;final List<RuntimeException> errors=new ArrayList<>();
  final ServerAnimations server=new ServerAnimations(now::get,(v,bytes)->{Message message=AnimationWire.decode(((Wire.AnimationData)Wire.decode(bytes)).bytes());if(message instanceof Stop stop){stops.add(stop);if(failStops)throw new IllegalStateException("Injected Stop failure");}if(message instanceof Pose&&failPoses)throw new IllegalStateException("Injected Pose failure");sent.add(message);sentByViewer.computeIfAbsent(v,key->new ArrayList<>()).add(message);},actor->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){public boolean alive(){return true;}public Map<UUID,Binding> viewers(){return viewers.getOrDefault(actor,Map.of());}}),name->true,errors::add);
  final Owner owner=server.owner("test");
  Harness(int schema){server.avatarAdmission((o,a,v)->true);server.negotiate(viewer,1,schema);}
  Target target(){UUID actor=UUID.randomUUID();viewers.put(actor,Map.of(viewer,new Binding("test:world",actor.hashCode()&0x7fffffff,actor)));return owner.track(actor);}
  Stream stream(){return owner.openStream(target(),layer("stream",0),AvatarRigSchema.rig());}
  void tick(long delta){now.addAndGet(delta);server.tick();for(Message m:List.copyOf(sent))if(m instanceof Chunk c)server.assetReady(viewer,c.hash());}
  void settle(){for(int i=0;i<3;i++)tick(50);}
  List<Pose> poses(){return sent.stream().filter(Pose.class::isInstance).map(Pose.class::cast).toList();}
  int cost()throws Exception{return cost(viewer);}
  int cost(UUID recipient)throws Exception{var method=ServerAnimations.class.getDeclaredMethod("deliveredExpressionCost",UUID.class,long.class);method.setAccessible(true);return (int)method.invoke(server,recipient,now.get());}
  List<Pose> poses(UUID recipient){return sentByViewer.getOrDefault(recipient,List.of()).stream().filter(Pose.class::isInstance).map(Pose.class::cast).toList();}
 }
 @Test void typedUpgradeWithdrawsLegacyDeliveryAndEmptyClearCannotDowngradeCapability(){
  var h=new Harness(10);var stream=h.stream();assertTrue(stream.publish(PoseFrame.full(1,Map.of(),ordinary())));h.settle();assertEquals(1,h.poses().size());
  h.failStops=true;assertTrue(stream.publish(PoseFrame.full(2,Map.of(),raw(1e30f))));h.tick(50);assertEquals(1,h.server.diagnostics().get("pendingStops"));assertEquals(1,h.poses().size());Stop old=h.stops.getLast();
  assertTrue(stream.publish(PoseFrame.full(3,Map.of(),new ScalarPose(Map.of()))));h.tick(50);assertEquals(1,h.poses().size());
  h.failStops=false;h.tick(250);assertEquals(old,h.stops.getLast());assertEquals(0,h.server.diagnostics().get("pendingStops"));assertEquals(1,h.poses().size());
  h.server.disconnect(h.viewer);h.server.negotiate(h.viewer,2,10);h.tick(50);assertEquals(1,h.poses().size());
  h.server.negotiate(h.viewer,2,11);h.tick(50);assertEquals(2,h.poses().size());assertTrue(h.poses().getLast().scalarPose().values().isEmpty());assertTrue(h.poses().getLast().scalarPose().binary32().isEmpty());h.server.shutdown();
 }
 @Test void streamPeaksAndMixedOrdinaryCostsSurviveFailedReplacementAndPendingStop()throws Exception{
  var h=new Harness(11);Clip c=scalarClip("test");h.owner.registerClip(c);for(int i=0;i<14;i++)h.owner.play(h.target(),layer("base",0),c.id(),PLAYBACK);h.settle();
  var stream=h.stream();assertTrue(stream.publish(PoseFrame.full(1,Map.of(),raw(1e30f))));h.settle();assertEquals(14*(3900+78*8)+72*24,h.cost());
  h.failPoses=true;assertTrue(stream.publish(PoseFrame.full(2,Map.of(),new ScalarPose(Map.of()))));h.tick(50);assertEquals(72,h.poses().getLast().scalarPose().binary32().size());assertEquals(65064,h.cost());
  h.failPoses=false;h.tick(50);assertTrue(h.poses().getLast().scalarPose().binary32().isEmpty());assertEquals(65064,h.cost());
  h.failStops=true;stream.close();assertEquals(1,h.server.diagnostics().get("pendingStops"));assertEquals(65064,h.cost());
  assertThrows(AnimationCapacityException.class,()->h.owner.play(h.target(),layer("extra",0),c.id(),PLAYBACK));
  h.failStops=false;h.tick(250);assertEquals(63336,h.cost());h.server.shutdown();
 }
 @Test void upgradingStreamOverBudgetIsAtomicAndCanRetrySameRevisionAfterCapacityReleases(){
  var h=new Harness(11);Clip c=scalarClip("test");h.owner.registerClip(c);var playing=new ArrayList<Playing>();for(int i=0;i<15;i++)playing.add(h.owner.play(h.target(),layer("base",0),c.id(),PLAYBACK));h.settle();
  var stream=h.stream();stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.tick(50);
  assertThrows(AnimationCapacityException.class,()->stream.publish(PoseFrame.full(2,Map.of(),raw(1e10f))));h.tick(50);assertFalse(h.poses().getLast().scalarPose().requiresBinary32Data());
  playing.getLast().close();assertTrue(stream.publish(PoseFrame.full(2,Map.of(),raw(1e10f))));h.tick(50);assertTrue(h.poses().getLast().scalarPose().requiresBinary32Data());h.server.shutdown();
 }
 @Test void unsupportedRequiredTypedSceneStaysPreparingUntilExplicitTimeout(){
  var h=new Harness(10);Target target=h.target(),peer=h.target();Scene scene=h.owner.playScene(List.of(),List.of(new StreamRole("actor",target,layer("stream",0),AvatarRigSchema.rig()),new StreamRole("peer",peer,layer("peer",0),AvatarRigSchema.rig())),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(target.id(),peer.id()),Set.of(h.viewer));
  scene.streams().get("peer").publish(PoseFrame.full(1,Map.of(),ordinary()));
  scene.streams().get("actor").publish(PoseFrame.full(1,Map.of(),raw(1e30f)));h.tick(50);assertEquals(SceneState.PREPARING,scene.state());assertTrue(h.sent.stream().noneMatch(m->m instanceof SceneStart||m instanceof ScenePart));h.tick(5000);assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());h.server.shutdown();
 }
 @Test void newOrdinaryDeliveryDuringTypedFadeReservesItsCompositionWork()throws Exception{
  var h=new Harness(11);var stream=h.owner.openStream(h.target(),layer("fade",500),AvatarRigSchema.rig());stream.publish(PoseFrame.full(1,Map.of(),raw(1e30f)));h.settle();stream.close();
  Clip c=scalarClip("test");h.owner.registerClip(c);h.owner.play(h.target(),layer("ordinary",0),c.id(),PLAYBACK);h.settle();assertEquals(72*24+3900+78*8,h.cost());
  h.tick(501);assertEquals(3900+78*8,h.cost());h.server.shutdown();
 }
 @Test void typedArrivalChargesOrdinaryLayersAlreadyFading()throws Exception{
  var h=new Harness(11);Clip c=scalarClip("test");h.owner.registerClip(c);var ordinary=h.owner.play(h.target(),layer("ordinary",500),c.id(),PLAYBACK);h.settle();ordinary.close();assertEquals(3900,h.cost());
  var stream=h.stream();stream.publish(PoseFrame.full(1,Map.of(),raw(1e30f)));h.tick(50);assertEquals(3900+78*8+72*24,h.cost());h.server.shutdown();
 }
 @Test void ordinaryStreamWithZeroBaseWorkStillReservesTargetsDuringFade()throws Exception{
  var h=new Harness(11);var ordinary=h.owner.openStream(h.target(),layer("ordinary",500),AvatarRigSchema.rig());ordinary.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();ordinary.close();assertEquals(0,h.cost());
  var typed=h.stream();typed.publish(PoseFrame.full(1,Map.of(),raw(1e30f)));h.tick(50);assertEquals(72*24+8,h.cost());h.server.shutdown();
 }
 @Test void sceneStreamRigUsesTheSameChecksAsStandaloneStream(){
  var h=new Harness(11);Target a=h.target(),b=h.target();assertThrows(IllegalArgumentException.class,()->h.owner.playScene(List.of(),List.of(new StreamRole("a",a,layer("a",0),Animations.WOLF),new StreamRole("b",b,layer("b",0))),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a.id(),b.id()),Set.of(h.viewer)));assertEquals(0,h.server.diagnostics().get("layers"));h.server.shutdown();
 }
 @Test void typedNestedStreamSceneStartsAtomicallyAndOmitsUnsupportedOptionalViewer(){
  var h=new Harness(11);UUID old=UUID.randomUUID();h.server.negotiate(old,1,10);Target a=h.target(),b=h.target();for(Target target:List.of(a,b)){var map=new HashMap<>(h.viewers.get(target.id()));map.put(old,new Binding("test:world",target.id().hashCode()&0x7fffffff,target.id()));h.viewers.put(target.id(),map);}
  var scene=h.owner.playScene(List.of(),List.of(new StreamRole("a",a,layer("a",0),AvatarRigSchema.rig()),new StreamRole("b",b,layer("b",0),AvatarRigSchema.rig())),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a.id(),b.id()),Set.of(h.viewer));
  scene.streams().get("a").publish(PoseFrame.full(1,Map.of(),raw(1e30f)));scene.streams().get("b").publish(PoseFrame.full(1,Map.of(),raw(1e10f)));h.tick(50);assertEquals(SceneState.RUNNING,scene.state());var parts=h.sent.stream().filter(ScenePart.class::isInstance).map(ScenePart.class::cast).toList();assertEquals(1,parts.stream().map(ScenePart::transfer).distinct().count());var bytes=new java.io.ByteArrayOutputStream();parts.stream().sorted(Comparator.comparingInt(ScenePart::index)).forEach(part->bytes.writeBytes(part.data()));var sceneMessage=AnimationWire.decodeScene(bytes.toByteArray());assertEquals(2,sceneMessage.roles().size());for(Message role:sceneMessage.roles())assertEquals(72,((Pose)role).scalarPose().binary32().size());h.server.shutdown();
 }
 @Test void fullDeltaAndReconnectRetainOneAtomicTypedSnapshot(){
  var h=new Harness(11);var stream=h.stream();stream.publish(PoseFrame.full(1,Map.of(),raw(1e30f)));h.tick(50);
  assertFalse(stream.publish(new PoseFrame(3,2,Map.of(),Map.of(),ordinary())));assertTrue(stream.publish(new PoseFrame(2,1,Map.of(),Map.of(),ordinary())));h.tick(50);assertEquals(ordinary(),h.poses().getLast().scalarPose());
  assertTrue(stream.publish(new PoseFrame(3,2,Map.of(),Map.of(),raw(-1e30f))));h.tick(50);h.server.disconnect(h.viewer);h.server.negotiate(h.viewer,2,11);h.tick(50);assertTrue(h.poses().getLast().initial());assertEquals(raw(-1e30f),h.poses().getLast().scalarPose());h.server.shutdown();
 }
 static UUID modernObserver(Harness h,Target target){UUID modern=UUID.randomUUID();h.server.negotiate(modern,1,11);var viewers=new HashMap<>(h.viewers.get(target.id()));viewers.put(modern,new Binding("test:world",999,target.id()));h.viewers.put(target.id(),viewers);return modern;}
 static List<Playing> fifteenOrdinary(Harness h){Clip clip=scalarClip("test");h.owner.registerClip(clip);var result=new ArrayList<Playing>();for(int i=0;i<15;i++)result.add(h.owner.play(h.target(),layer("ordinary",0),clip.id(),PLAYBACK));h.settle();return result;}
 static void pendingShape(Harness h,UUID viewer,int targets,boolean typed,int cost)throws Exception{
  var f=ServerAnimations.class.getDeclaredField("pendingStops");f.setAccessible(true);var byViewer=(Map<?,?>)f.get(h.server);var stops=(Map<?,?>)byViewer.get(viewer);assertNotNull(stops);assertEquals(1,stops.size());Object pending=stops.values().iterator().next();
  var workField=pending.getClass().getDeclaredField("work");workField.setAccessible(true);Object work=workField.get(pending);var targetMethod=work.getClass().getDeclaredMethod("targets");targetMethod.setAccessible(true);var typedMethod=work.getClass().getDeclaredMethod("typed");typedMethod.setAccessible(true);var baseMethod=work.getClass().getDeclaredMethod("base");baseMethod.setAccessible(true);
  assertEquals(targets,targetMethod.invoke(work));assertEquals(typed,typedMethod.invoke(work));assertEquals(0,baseMethod.invoke(work));var costField=pending.getClass().getDeclaredField("cost");costField.setAccessible(true);assertEquals(cost,costField.getInt(pending));var typedField=pending.getClass().getDeclaredField("typed");typedField.setAccessible(true);assertEquals(typed,typedField.getBoolean(pending));
 }
 @Test void overloadedLegacyObserverCannotBlockTypedUpgradeForModernObserver()throws Exception{
  var h=new Harness(10);fifteenOrdinary(h);Target target=h.target();UUID modern=modernObserver(h,target);var stream=h.owner.openStream(target,layer("shared",0),AvatarRigSchema.rig());stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();
  assertEquals(58500,h.cost());assertEquals(0,h.cost(modern));assertEquals(1,h.poses(h.viewer).size());assertEquals(1,h.poses(modern).size());
  assertTrue(stream.publish(PoseFrame.full(2,Map.of(),raw(1e10f))));assertEquals(58500,h.cost());assertEquals(0,h.cost(modern));h.tick(50);
  assertEquals(58500,h.cost());assertEquals(1728,h.cost(modern));assertEquals(1,h.poses(h.viewer).size());assertEquals(72,h.poses(modern).getLast().scalarPose().binary32().size());assertEquals(0,h.server.diagnostics().get("pendingStops"));
  assertDoesNotThrow(()->h.owner.play(h.target(),layer("sixteenth",0),scalarClip("test").id(),PLAYBACK));h.settle();assertEquals(62400,h.cost());h.server.shutdown();
 }
 @Test void failedLegacyWithdrawalKeepsOnlyAcceptedOrdinaryShapeAcrossClearAndEpoch()throws Exception{
  var h=new Harness(10);fifteenOrdinary(h);Target target=h.target();UUID modern=modernObserver(h,target);var stream=h.owner.openStream(target,layer("shared",0),AvatarRigSchema.rig());stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();
  // A larger ordinary publication also fails. It must not become the old peer's accepted shape.
  var wider=new HashMap<String,ScalarValue>();raw(0).binary32().forEach((key,value)->wider.put(key,new ScalarValue(value.unit(),0,CurveInterpolation.LINEAR)));h.failPoses=true;stream.publish(PoseFrame.full(2,Map.of(),new ScalarPose(wider)));h.tick(50);h.failPoses=false;
  h.failStops=true;assertTrue(stream.publish(PoseFrame.full(3,Map.of(),raw(1e30f))));h.tick(50);pendingShape(h,h.viewer,1,false,0);assertEquals(58500,h.cost());assertEquals(1728,h.cost(modern));Stop exact=h.stops.getLast();assertEquals(h.poses(h.viewer).getFirst().session(),exact.session());
  assertTrue(stream.publish(PoseFrame.full(4,Map.of(),new ScalarPose(Map.of()))));h.tick(50);pendingShape(h,h.viewer,1,false,0);assertEquals(58500,h.cost());assertEquals(1,h.poses(h.viewer).size());
  h.tick(250);assertEquals(exact,h.stops.getLast());pendingShape(h,h.viewer,1,false,0);
  // A new epoch discards the old delivery and its pending Stop. Schema10 still cannot rejoin it.
  h.server.negotiate(h.viewer,2,10);assertEquals(0,h.server.diagnostics().get("pendingStops"));assertEquals(0,h.cost());h.failStops=false;h.settle();assertEquals(58500,h.cost());assertEquals(1,h.poses(h.viewer).size());
  // Remove unrelated ordinary audiences, then reconnect this observer with the supported schema.
  for(var entry:List.copyOf(h.viewers.entrySet()))if(!entry.getKey().equals(target.id()))h.viewers.put(entry.getKey(),Map.of());h.server.negotiate(h.viewer,3,11);h.settle();assertEquals(2,h.poses(h.viewer).size());assertTrue(h.poses(h.viewer).getLast().initial());assertTrue(h.poses(h.viewer).getLast().scalarPose().binary32().isEmpty());assertEquals(1728,h.cost());h.server.shutdown();
 }
 @Test void failedTypedReplacementDoesNotContaminateAcceptedOrdinaryStopShape()throws Exception{
  var h=new Harness(11);var stream=h.stream();stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();h.failPoses=true;stream.publish(PoseFrame.full(2,Map.of(),raw(1e30f)));h.tick(50);assertEquals(0,h.cost());assertEquals(1,h.poses().size());
  h.failStops=true;stream.close();pendingShape(h,h.viewer,1,false,0);assertEquals(0,h.cost());h.failStops=false;h.tick(250);assertEquals(0,h.server.diagnostics().get("pendingStops"));h.server.shutdown();
 }
 @Test void overloadedUnsupportedRequiredViewerStillWaitsForCapabilityAndTimesOut(){
  var h=new Harness(10);fifteenOrdinary(h);Target a=h.target(),b=h.target();var scene=h.owner.playScene(List.of(),List.of(new StreamRole("a",a,layer("a",0),AvatarRigSchema.rig()),new StreamRole("b",b,layer("b",0),AvatarRigSchema.rig())),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a.id(),b.id()),Set.of(h.viewer));
  assertTrue(scene.streams().get("a").publish(PoseFrame.full(1,Map.of(),raw(1e30f))));assertTrue(scene.streams().get("b").publish(PoseFrame.full(1,Map.of(),raw(1e10f))));h.tick(50);assertEquals(SceneState.PREPARING,scene.state());assertTrue(h.sent.stream().noneMatch(message->message instanceof ScenePart));h.tick(5000);assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());h.server.shutdown();
 }
 @Test void sameEpochCapabilityUpgradeDoesNotBypassPendingStopOrMixedBudget()throws Exception{
  var h=new Harness(10);var playing=fifteenOrdinary(h);Target target=h.target();UUID modern=modernObserver(h,target);var stream=h.owner.openStream(target,layer("shared",0),AvatarRigSchema.rig());stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();
  h.failStops=true;assertTrue(stream.publish(PoseFrame.full(2,Map.of(),raw(1e10f))));h.tick(50);pendingShape(h,h.viewer,1,false,0);Stop exact=h.stops.getLast();
  h.server.negotiate(h.viewer,1,11);h.tick(50);pendingShape(h,h.viewer,1,false,0);assertEquals(1,h.poses(h.viewer).size());assertEquals(58500,h.cost());
  assertThrows(AnimationCapacityException.class,()->stream.publish(PoseFrame.full(3,Map.of(),raw(1e30f))));assertEquals(raw(1e10f),h.poses(modern).getLast().scalarPose());
  h.failStops=false;h.tick(250);assertEquals(exact,h.stops.getLast());assertEquals(0,h.server.diagnostics().get("pendingStops"));assertEquals(1,h.poses(h.viewer).size());assertEquals(58500,h.cost());
  playing.getLast().close();assertTrue(stream.publish(PoseFrame.full(3,Map.of(),raw(1e30f))));h.tick(50);assertTrue(h.poses(h.viewer).getLast().initial());assertEquals(raw(1e30f),h.poses(h.viewer).getLast().scalarPose());assertEquals(65064,h.cost());h.server.shutdown();
 }
 @Test void capabilityChangeBetweenPublishAndSendRechecksExistingDeliveryBudget()throws Exception{
  var h=new Harness(10);var playing=fifteenOrdinary(h);Target target=h.target();UUID modern=modernObserver(h,target);var stream=h.owner.openStream(target,layer("shared",0),AvatarRigSchema.rig());stream.publish(PoseFrame.full(1,Map.of(),ordinary()));h.settle();
  assertTrue(stream.publish(PoseFrame.full(2,Map.of(),raw(1e30f))));h.server.negotiate(h.viewer,1,11);h.tick(50);assertEquals(1,h.poses(h.viewer).size());assertEquals(ordinary(),h.poses(h.viewer).getLast().scalarPose());assertEquals(58500,h.cost());assertEquals(raw(1e30f),h.poses(modern).getLast().scalarPose());var rejectedField=stream.getClass().getSuperclass().getDeclaredField("budgetRejected");rejectedField.setAccessible(true);assertTrue(((Set<?>)rejectedField.get(stream)).contains(h.viewer));
  playing.getLast().close();h.tick(50);assertFalse(h.poses(h.viewer).getLast().initial());assertEquals(raw(1e30f),h.poses(h.viewer).getLast().scalarPose());assertEquals(65064,h.cost());assertFalse(((Set<?>)rejectedField.get(stream)).contains(h.viewer));h.server.shutdown();
 }
 @Test void typedSchemaRejectsWorldFaceUnknownBonesAndUnits(){
  for(String target:List.of("root-motion.x","transition.worldY","face.open","bone.unknown.rx","item.main.rx"))assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validate(new ScalarPose(Map.of(),Map.of(target,new Binary32Value(ScalarUnit.PIXELS,0,CurveInterpolation.STEP)))));
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateBinary32("bone.root.rx",ScalarUnit.PIXELS));
  for(float f:new float[]{1e10f,1e30f,Float.POSITIVE_INFINITY,Float.NaN})assertDoesNotThrow(()->AvatarRigSchema.validate(raw(f)));
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateValue("bone.root.height",1e10));
 }
}
