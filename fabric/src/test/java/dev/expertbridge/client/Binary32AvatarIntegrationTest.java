package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.*;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.model.*;
import org.junit.jupiter.api.Test;
import java.lang.reflect.*;
import java.util.*;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;
/** Production codec -> shared sampler -> layer adapter -> actual role/physics/late-clamp path. */
class Binary32AvatarIntegrationTest {
 static final String TARGET="bone.root.height";static final UUID ID=UUID.randomUUID();
 static Layer layer(Blend blend){return new Layer("test",0,blend,1,Map.of(),0,0);}
 static ClientAnimations.Sample sample(float weight,Blend blend,Map<String,Double> scalars,Map<String,Integer> raw){return new ClientAnimations.Sample(ID,layer(blend),weight,Map.of(),scalars,raw);}
 static Clip clip(float height){return new Clip(new ActionId("test:typed"),AvatarRigSchema.rig(),1000,List.of(),List.of(),List.of(),0,1000,new ScalarProgram(List.of(ScalarNode.binary32(height),ScalarNode.binary32(31f)),List.of(new ScalarOutput(TARGET,ScalarUnit.PIXELS,0,ValueType.BINARY32_DATA),new ScalarOutput("bone.root.rx",ScalarUnit.DEGREES,1,ValueType.BINARY32_DATA))),true);}
 static int bits(float value){return Float.floatToRawIntBits(value);}
 static AvatarScalarAdapter.Pose decoded(float height){Clip decoded=AnimationWire.decodeClip(AnimationWire.encodeClip(clip(height)));AvatarRigSchema.validate(decoded);var channels=AnimationMath.sampleChannels(decoded,250);return AvatarScalarAdapter.compose(List.of(sample(1,Blend.REPLACE_REST,channels.scalars(),channels.binary32())));}
 @Test void wideFinitePayloadReachesRoleGroundingPhysicsAndLateClampWithoutDoubleLeak(){
  for(float height:new float[]{1e10f,1e30f}){
   var composed=decoded(height);assertEquals(bits(height),bits(composed.bones().get("root").height));assertTrue(composed.channels().isEmpty());
   for(boolean initiator:new boolean[]{false,true})for(boolean duet:new boolean[]{false,true})for(float join:new float[]{0,.5f,1}){
    BoneTransform raw=new BoneTransform();raw.height=height;raw.rx=31;
    var expected=AuthoredPoseCoordinates.resolve(Map.of("root",raw),3,join,initiator,duet);var actual=AuthoredPoseCoordinates.resolve(composed.bones(),3,join,initiator,duet);
    assertEquals(bits(expected.get("root").height),bits(actual.get("root").height));assertTrue(Float.isFinite(actual.get("root").height));
    var rig=new RigPoseAssembler(false).assemble(actual,RootPivot.CENTER,0,0,0,new ModelShapeData());assertTrue(rig.frame(NpcBone.ROOT).getPositionMatrix().isFinite());
    assertEquals(bits(NpcBone.ROOT.clamped(expected.get("root")).height),bits(NpcBone.ROOT.clamped(actual.get("root")).height));
   }
  }
 }
 @Test void layerPlanningUsesFloatForEarlierOrdinaryContributorsButLeavesOthersDouble(){
  var first=sample(.7f,Blend.REPLACE_REST,Map.of(TARGET,.10000000000001,"face.x",.12345678912345),Map.of());
  var second=sample(.3f,Blend.ADDITIVE,Map.of(),Map.of(TARGET,bits(1e30f)));
  var result=AvatarScalarAdapter.compose(List.of(first,second));float prior=0f+((float).10000000000001-0f)*.7f;float expected=prior+1e30f*.3f;
  assertEquals(bits(expected),bits(result.bones().get("root").height));assertFalse(result.channels().containsKey(TARGET));assertEquals(.12345678912345*(double).7f,result.channels().get("face.x"));
  var zero=sample(0,Blend.REPLACE_REST,Map.of(),Map.of(TARGET,bits(Float.NaN)));var unchanged=AvatarScalarAdapter.compose(List.of(first,zero));assertTrue(unchanged.channels().containsKey(TARGET));
 }
 @Test void layerEndpointsPayloadMaskAndBudgetAreExplicit(){
  for(int payload:new int[]{0x80000000,0x7f800000,0xff800000,0x7fc01234}){var result=AvatarScalarAdapter.compose(List.of(sample(1,Blend.REPLACE_REST,Map.of(),Map.of(TARGET,payload))));assertEquals(payload,bits(result.bones().get("root").height));}
  var interior=AvatarScalarAdapter.compose(List.of(sample(.5f,Blend.REPLACE_REST,Map.of(),Map.of(TARGET,bits(Float.POSITIVE_INFINITY)))));assertTrue(Float.isInfinite(interior.bones().get("root").height));
  var mask=new Layer("masked",0,Blend.REPLACE_REST,1,Map.of("root",Set.of(Channel.ROTATION)),0,0);var masked=new ClientAnimations.Sample(ID,mask,1,Map.of(),Map.of(),Map.of(TARGET,bits(1e30f)));assertTrue(AvatarScalarAdapter.compose(List.of(masked)).bones().isEmpty());
  assertThrows(IllegalArgumentException.class,()->AvatarScalarAdapter.compose(List.of(sample(1,Blend.REPLACE_REST,Map.of(),Map.of(TARGET,0))),new AnimationExpressions.Budget(7)));
  assertThrows(IllegalArgumentException.class,()->new ClientAnimations.Sample(ID,layer(Blend.REPLACE_REST),1,Map.of(),Map.of(TARGET,1D),Map.of(TARGET,0)));
  assertThrows(IllegalArgumentException.class,()->AvatarScalarAdapter.compose(List.of(sample(0,Blend.REPLACE_REST,Map.of(TARGET,Double.NaN),Map.of()))));
 }
 @Test void transitionRootUsesComposedBonesAndSourceLateGroundClamp(){
  var pose=decoded(1e30f);var channels=Map.of("transition.worldX",12D,"transition.worldY",9D,"transition.worldZ",4D,"transition.groundY",8D,"transition.yaw",30D,"transition.scale",1D,"transition.grounding",1D);
  var root=ClientAvatarRoot.resolve(channels,pose.bones());assertEquals(8D-ImportedTransitionGrounding.scaledFloor(pose.bones(),1),root.worldY());assertTrue(Double.isFinite(root.worldY()));
  assertThrows(IllegalArgumentException.class,()->ClientAvatarRoot.resolve(Map.of(TARGET,1e30,"transition.worldX",12D)));
 }
 @Test void meaningfulInfinityClampsButRepeatedSourcePhysicsNaNIsDiagnosed()throws Exception{
  var composed=decoded(Float.MAX_VALUE);var converted=AuthoredPoseCoordinates.resolve(composed.bones(),0,1,true,false);assertTrue(Float.isInfinite(converted.get("root").height));assertTrue(Float.isFinite(NpcBone.ROOT.clamped(converted.get("root")).height));
  var physics=new BodyPhysics();var breast=new BreastData();breast.enabled=true;breast.physics=true;breast.bounce=1;
  for(int tick=0;tick<2;tick++)physics.tick(new ActorMotionInput(0,0,0,0,tick),breast,converted);assertTrue(Float.isFinite(physics.breastBounce));
  physics.tick(new ActorMotionInput(0,0,0,0,2),breast,converted);assertTrue(Float.isNaN(physics.breastBounce));
  Method check=ClientAvatarRuntime.class.getDeclaredMethod("validatePhysics",BodyPhysics.class);check.setAccessible(true);var failure=assertThrows(InvocationTargetException.class,()->check.invoke(null,physics));assertTrue(failure.getCause().getMessage().contains("Source-nonfinite"));
 }
 static Field field(Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
 static ScalarPose snapshot(float value){return new ScalarPose(Map.of(),Map.of(TARGET,new Binary32Value(ScalarUnit.PIXELS,bits(value),CurveInterpolation.LINEAR)));}
 @SuppressWarnings("unchecked") static Object stream()throws Exception{
  field(ClientAnimations.class,"offset").setLong(null,0);Class<?> live=Class.forName("dev.expertbridge.client.ClientAnimations$Live");var ctor=live.getDeclaredConstructors()[0];ctor.setAccessible(true);
  var actor=new AnimationWire.Actor(ID,1,Kind.MODEL,new Binding("test:world",-1,ID,1,""));Object result=ctor.newInstance(ID,ID,actor,layer(Blend.REPLACE_REST),0L,0L);return result;
 }
 @SuppressWarnings("unchecked") static void add(Object stream,long time,ScalarPose snapshot)throws Exception{Class<?> timed=Class.forName("dev.expertbridge.client.ClientAnimations$Timed");var ctor=timed.getDeclaredConstructors()[0];ctor.setAccessible(true);((Deque<Object>)field(stream.getClass(),"poses").get(stream)).addLast(ctor.newInstance(time,Map.of(),snapshot));}
 static ClientAnimations.Sample at(Object stream,long now)throws Exception{var method=stream.getClass().getDeclaredMethod("sample",long.class);method.setAccessible(true);return (ClientAnimations.Sample)method.invoke(stream,now);}
 @Test void actualBufferedSamplerKeepsTypedLeftUntilEmptyEndpointAndCachesOneResult()throws Exception{
  Object live=stream();add(live,0,snapshot(1e30f));add(live,100,snapshot(2e30f));ClientAnimations.beginEvaluationCycle();var mid=at(live,150);assertEquals(bits(1e30f+(2e30f-1e30f)*.5f),mid.binary32().get(TARGET));assertTrue(mid.scalars().isEmpty());assertSame(mid,at(live,175));
  assertSame(ClientAnimations.avatarPose(List.of(mid)),ClientAnimations.avatarPose(List.of(mid)));
  add(live,200,new ScalarPose(Map.of()));ClientAnimations.beginEvaluationCycle();assertTrue(at(live,250).binary32().containsKey(TARGET));ClientAnimations.beginEvaluationCycle();assertTrue(at(live,300).binary32().isEmpty());
 }
 @Test void actualBufferedSamplerHoldsTypeSwitchAndUsesSharedBudget()throws Exception{
  Object live=stream();add(live,0,snapshot(1e30f));add(live,100,new ScalarPose(Map.of(TARGET,new ScalarValue(ScalarUnit.PIXELS,2,CurveInterpolation.LINEAR))));ClientAnimations.beginEvaluationCycle();assertTrue(at(live,150).binary32().containsKey(TARGET));ClientAnimations.beginEvaluationCycle();var endpoint=at(live,200);assertEquals(2D,endpoint.scalars().get(TARGET));assertTrue(endpoint.binary32().isEmpty());
  Object raw=stream();add(raw,0,snapshot(1));ClientAnimations.beginEvaluationCycle();field(ClientAnimations.class,"scalarBudget").set(null,new AnimationExpressions.Budget(15));assertNull(at(raw,100));assertTrue(field(raw.getClass(),"stopped").getBoolean(raw));
 }
 @Test void actualStreamFadeFreezesSamplingAndCachedCompositionConsumesOnce()throws Exception{
  Object live=stream();add(live,0,snapshot(10));add(live,100,snapshot(20));field(live.getClass(),"stopped").setBoolean(live,true);field(live.getClass(),"stop").setLong(live,150);field(live.getClass(),"fade").setInt(live,200);
  ClientAnimations.beginEvaluationCycle();var sampled=at(live,200);assertEquals(.75f,sampled.weight());assertEquals(bits(15),sampled.binary32().get(TARGET));
  var budget=(AnimationExpressions.Budget)field(ClientAnimations.class,"scalarBudget").get(null);int before=budget.remaining();var pose=ClientAnimations.avatarPose(List.of(sampled));assertEquals(before-8,budget.remaining());assertSame(pose,ClientAnimations.avatarPose(List.of(sampled)));assertEquals(before-8,budget.remaining());
  ClientAnimations.beginEvaluationCycle();assertNull(at(live,350));
 }
 @SuppressWarnings("unchecked") @Test void typedStreamRequiresActualActiveReplacementBinding()throws Exception{
  UUID actor=UUID.randomUUID(),token=UUID.randomUUID();var pose=new AnimationWire.Pose(new AnimationWire.Actor(actor,1,Kind.PLAYER,new Binding("test:world",1,actor)),UUID.randomUUID(),ID,true,layer(Blend.REPLACE_REST),0,0,Map.of(),snapshot(1e30f));
  var validate=ClientAnimations.class.getDeclaredMethod("validatePose",AnimationWire.Pose.class);validate.setAccessible(true);
  assertThrows(InvocationTargetException.class,()->validate.invoke(null,pose));
  var bindings=(Map<UUID,Object>)field(ClientAvatars.class,"bindings").get(null);var assets=(AvatarAssetCache<Object>)field(ClientAvatars.class,"assets").get(null);
  Class<?> assetType=Class.forName("dev.expertbridge.client.ClientAvatars$Asset"),liveType=Class.forName("dev.expertbridge.client.ClientAvatars$Live");var assetCtor=assetType.getDeclaredConstructors()[0];assetCtor.setAccessible(true);var liveCtor=liveType.getDeclaredConstructors()[0];liveCtor.setAccessible(true);
  var recipe=new Avatars.HumanoidRecipe(Map.of(),Avatars.RootAnchor.CENTER,0,"",1);
  try{
   for(Avatars.Mode mode:List.of(Avatars.Mode.NATIVE_APPEARANCE,Avatars.Mode.REPLACE)){
    var profile=new Avatars.Profile("typed_binding",mode,Set.of(),List.of(),recipe);String hash=AvatarProfiles.hash(AvatarProfiles.encode(profile));assets.put(hash,assetCtor.newInstance(profile,1),1,key->false,key->{});bindings.put(token,liveCtor.newInstance(new Avatars.Binding(token,actor,hash,1,new Avatars.Placement("test:world",0,0,0,0,1)),Long.MAX_VALUE));
    if(mode==Avatars.Mode.REPLACE)assertDoesNotThrow(()->validate.invoke(null,pose));else assertThrows(InvocationTargetException.class,()->validate.invoke(null,pose));
   }
   Object current=bindings.get(token);var bindingAccessor=liveType.getDeclaredMethod("binding");bindingAccessor.setAccessible(true);bindings.put(token,liveCtor.newInstance(bindingAccessor.invoke(current),0L));assertThrows(InvocationTargetException.class,()->validate.invoke(null,pose));
  }finally{bindings.remove(token);assets.clear();}
 }

 @Test void logicalTickCyclesAdvanceWithoutRenderingAndTelemetryDoesNotResample()throws Exception{
  Object live=stream();add(live,0,snapshot(10));add(live,100,snapshot(20));
  ClientAnimations.beginEvaluationCycle();var first=at(live,125);assertEquals(bits(12.5f),first.binary32().get(TARGET));
  ClientAnimations.labFrame();assertSame(first,at(live,150)); // Telemetry after camera extraction cannot split one frame.
  ClientAnimations.beginEvaluationCycle();var next=at(live,175);assertEquals(bits(17.5f),next.binary32().get(TARGET));assertNotSame(first,next);
  var budget=(AnimationExpressions.Budget)field(ClientAnimations.class,"scalarBudget").get(null);int remaining=budget.remaining();var invalidate=ClientAnimations.class.getDeclaredMethod("invalidate",live.getClass());invalidate.setAccessible(true);invalidate.invoke(null,live);assertEquals(remaining,budget.remaining());assertNotSame(next,at(live,180));assertEquals(remaining-16,budget.remaining());
 }

 @Test void sourcePhysicsDiagnosticHistoryFollowsSharedPhysicsAcrossBindingChanges()throws Exception{
  var method=ClientAvatarRuntime.class.getDeclaredMethod("typedPhysics",BodyPhysics.class,boolean.class);method.setAccessible(true);var body=new BodyPhysics();assertEquals(false,method.invoke(null,body,false));assertEquals(true,method.invoke(null,body,true));assertEquals(true,method.invoke(null,body,false));assertEquals(false,method.invoke(null,new BodyPhysics(),false));
 }

}
