package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import org.junit.jupiter.api.Test;
import org.joml.Matrix4f;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real compiled extraction and runtime body path, with inert native endpoints. */
class AvatarStanceMappedTest {
 @Test void actualMappedExtractionCarriesFrozenEquipmentLightingChoice()throws Exception{
  for(boolean lighting:new boolean[]{false,true}){
   var f=new AvatarStanceMappedFixture();f.installWithFixtureLightingAdmission(Avatars.Mode.REPLACE,false,lighting);f.extract();
   assertFalse(f.samples().isEmpty());var frame=f.render();assertNotNull(frame);assertEquals(lighting,frame.storedNormalLighting);
  }
 }

 @Test void importedCrawlAndSwimmingReachActualFrozenBodyAndSkinConsumer()throws Exception{
  for(boolean water:new boolean[]{false,true}){
   var f=new AvatarStanceMappedFixture();f.actor.water=water;f.install(Avatars.Mode.REPLACE,false);
   // Deliberately no ClientAvatars.extract yet. No stale render-state tag can authorize this.
   f.extract();assertEquals(1,f.samples().size(),"authored replacement must survive native "+(water?"swim":"crawl"));assertEquals(1,f.live.calls);
   var composed=ClientAnimations.avatarPose(f.samples());assertEquals(-91.901f,composed.bones().get("root").rx,1e-4);
   var frame=f.render();assertNotNull(frame);var bone=frame.body.pose().bones().get(dev.expertbridge.avatar.model.NpcBone.ROOT);assertTrue(Math.abs(bone.pitch())>1,"not upright rest pose");
   var mesh=ClientDeformableAvatarFrame.skin(frame.body,net.minecraft.resources.Identifier.fromNamespaceAndPath("test","skin"),15728880,ClientAvatarFirstPerson.View.WORLD);
   assertFalse(mesh.passes().getFirst().vertices().isEmpty());
   var expected=new Matrix4f().rotateY((float)Math.PI).scale(-.90234375f,-.90234375f,.90234375f).translate(0,-1.501f,0);
   assertTrue(expected.equals(frame.transform.matrix(AvatarForegroundTransform.Space.WORLD),1e-6f),"no native swim root rotation");
   var old=new ArrayList<>(mesh.passes().getFirst().vertices());f.actor.swimming=false;f.extract();var standingFlagFrame=f.render();assertNotNull(standingFlagFrame);assertEquals(old,ClientDeformableAvatarFrame.skin(standingFlagFrame.body,mesh.skin(),mesh.light(),ClientAvatarFirstPerson.View.WORLD).passes().getFirst().vertices());
  }
 }
 @Test void ordinaryNativeAndActivationPendingKeepStanceSuppression()throws Exception{
  for(int mode=0;mode<4;mode++)for(boolean water:new boolean[]{false,true}){
   var f=new AvatarStanceMappedFixture();f.actor.water=water;
   if(mode==1)f.install(Avatars.Mode.NATIVE_APPEARANCE,false);
   if(mode==2)f.install(Avatars.Mode.REPLACE,true);
   if(mode==3){var b=f.install(Avatars.Mode.REPLACE,false);f.clearAssets();}
   f.extract();assertTrue(f.samples().isEmpty(),"mode="+mode);assertEquals(0,f.live.calls);
  }
 }
 @Test void deathSleepFlightPassengerInvisibleSpectatorAndPreviewAreNotBroadened()throws Exception{
  for(int flag=0;flag<6;flag++){
   var f=new AvatarStanceMappedFixture();f.install(Avatars.Mode.REPLACE,false);
   switch(flag){case 0->f.actor.alive=false;case 1->f.actor.sleeping=true;case 2->f.actor.flying=true;case 3->f.actor.passenger=true;case 4->f.state.isInvisible=true;case 5->f.actor.spectator=true;}
   f.extract();assertTrue(f.samples().isEmpty(),"flag="+flag);assertEquals(0,f.live.calls);
  }
  var f=new AvatarStanceMappedFixture();f.install(Avatars.Mode.REPLACE,false);var preview=new AvatarStanceMappedFixture.Preview();AvatarStanceMappedFixture.invoke(f.extraction,"extract",new Class[]{AvatarStanceMappedFixture.Entity.class,AvatarStanceMappedFixture.LivingState.class},f.actor,preview);assertEquals(0,f.live.calls);
 }
 @Test void missingExpiredStoppedWrongEpochDisconnectedAndReplacedBindingsFailClosed()throws Exception{
  for(int state=0;state<8;state++){
   var f=new AvatarStanceMappedFixture();var b=f.install(Avatars.Mode.REPLACE,false);assertNotNull(f.eligibility());
   switch(state){case 0->f.expire(b);case 1->f.receive(new AvatarWire.Stop(1,b.token()));case 2->AvatarStanceMappedFixture.Bridge.epoch=2;case 3->AvatarStanceMappedFixture.Bridge.connected=false;case 4->f.actor.removed=true;case 5->f.mc.level.actors.put(f.actor.entityId,new AvatarStanceMappedFixture.Entity());case 6->f.mc.level=new AvatarStanceMappedFixture.World();case 7->f.install(Avatars.Mode.REPLACE,true);}
   assertNull(f.eligibility(),"state="+state);f.extract();assertTrue(f.samples().isEmpty());assertNull(f.render());
  }
 }
 @Test void dimensionIdentityReadyAndNativePreparationAreIndependentFences()throws Exception{
  for(int state=0;state<5;state++){
   var f=new AvatarStanceMappedFixture();var b=f.install(Avatars.Mode.REPLACE,false);
   switch(state){case 0->f.replaceBinding(new Avatars.Binding(b.token(),b.actor(),b.profileHash(),b.revision(),new Avatars.Placement("test:elsewhere",0,0,0,0,1)));case 1->f.replaceBinding(new Avatars.Binding(b.token(),UUID.randomUUID(),b.profileHash(),b.revision(),b.placement()));case 2->f.clearAssets();case 3->AvatarStanceMappedFixture.NativeAppearance.preparing=true;case 4->f.mc.level=null;}
   assertNull(f.eligibility());f.extract();assertTrue(f.samples().isEmpty());assertNull(f.render());
  }
 }
 @Test void actualWireStopClearsPreviouslyRenderedPoseAndStaleEpochBindCannotResurrect()throws Exception{
  var f=new AvatarStanceMappedFixture();var b=f.install(Avatars.Mode.REPLACE,false);f.extract();assertFalse(f.samples().isEmpty());assertNotNull(f.render());
  f.receive(new AvatarWire.Stop(1,b.token()));f.extract();assertTrue(f.samples().isEmpty());assertNull(f.render());
  f.receive(new AvatarWire.Bind(1,b,10000));assertNull(f.eligibility());
  AvatarStanceMappedFixture.Bridge.epoch=2;AvatarStanceMappedFixture.invoke(f.registry,"reset",new Class[]{});f.receive(new AvatarWire.Bind(1,b,10000));assertNull(f.eligibility());
  f.install(Avatars.Mode.REPLACE,false);f.extract();assertFalse(f.samples().isEmpty());assertNotNull(f.render());
 }
 @Test void skinIsPopulatedLaterWithoutBeingNeededForSuperclassExtraction()throws Exception{
  var f=new AvatarStanceMappedFixture();f.install(Avatars.Mode.REPLACE,false);f.state.skin=null;f.state.isSpectator=true;f.extract();assertFalse(f.samples().isEmpty());assertNull(f.render());f.state.skin=new Object();f.state.isSpectator=false;assertNotNull(f.render());
 }
 @Test void unchangedNativeFirstPersonItemStanceAndStandingSamplingStayNative()throws Exception{
  var f=new AvatarStanceMappedFixture();f.mc.player=f.actor;f.install(Avatars.Mode.REPLACE,false);
  var samples=(List<?>)AvatarStanceMappedFixture.invoke(f.extraction,"firstPersonSamples",new Class[]{AvatarStanceMappedFixture.Entity.class},f.actor);assertTrue(samples.isEmpty());
  f.actor.swimming=false;f.extract();assertFalse(f.samples().isEmpty());
 }

 @Test void preparedAssetsWithoutBindingAndWrongEpochOrHashAreNeverForeground()throws Exception{
  var f=new AvatarStanceMappedFixture();var b=f.install(Avatars.Mode.REPLACE,false);
  f.receive(new AvatarWire.Stop(1,b.token()));f.receive(new AvatarWire.Prepare(1,b.profileHash(),UUID.randomUUID()));
  assertNull(f.eligibility());f.extract();assertTrue(f.samples().isEmpty());
  var unknown=new Avatars.Binding(UUID.randomUUID(),f.actor.id,"0".repeat(64),1,b.placement());f.receive(new AvatarWire.Bind(1,unknown,10000));assertNull(f.eligibility());
  f.receive(new AvatarWire.Bind(2,new Avatars.Binding(UUID.randomUUID(),f.actor.id,b.profileHash(),1,b.placement()),10000));assertNull(f.eligibility());
  f.install(Avatars.Mode.REPLACE,false);assertNotNull(f.eligibility());
  AvatarStanceMappedFixture.invoke(f.registry,"reset",new Class[]{});assertNull(f.eligibility());f.install(Avatars.Mode.REPLACE,false);assertNotNull(f.eligibility());
 }
 @Test void actualWelcomeAndMappedExtractionOrderSupportTheSharedFence()throws Exception{
  var bridge=AvatarStanceMappedFixture.read("dev/expertbridge/client/ClientBridge");var welcome=bridge.methods.stream().filter(m->m.name.equals("welcome")).findFirst().orElseThrow();int epoch=-1,reset=-1,index=0;
  for(var ins:welcome.instructions){if(ins instanceof org.objectweb.asm.tree.FieldInsnNode f&&f.getOpcode()==org.objectweb.asm.Opcodes.PUTSTATIC&&f.name.equals("epoch"))epoch=index;
   if(ins instanceof org.objectweb.asm.tree.MethodInsnNode m&&m.owner.equals("dev/expertbridge/client/ClientAvatars")&&m.name.equals("reset"))reset=index;index++;}
  assertTrue(epoch>=0&&reset>epoch,"actual welcome assigns epoch before avatar registry reset");
  var avatar=AvatarStanceMappedFixture.read("net/minecraft/client/renderer/entity/player/AvatarRenderer");
  var extraction=avatar.methods.stream().filter(m->m.name.equals("extractRenderState")&&m.instructions.size()>20).findFirst().orElseThrow();int parent=-1,skin=-1,spectator=-1;index=0;
  for(var ins:extraction.instructions){if(ins instanceof org.objectweb.asm.tree.MethodInsnNode m&&m.getOpcode()==org.objectweb.asm.Opcodes.INVOKESPECIAL&&m.name.equals("extractRenderState"))parent=index;
   if(ins instanceof org.objectweb.asm.tree.FieldInsnNode f&&f.getOpcode()==org.objectweb.asm.Opcodes.PUTFIELD){if(f.name.equals("skin"))skin=index;if(f.name.equals("isSpectator"))spectator=index;}index++;}
  assertTrue(parent>=0&&skin>parent&&spectator>parent,"subclass skin/spectator are not current at superclass RETURN");
  var common=AvatarStanceMappedFixture.read("net/minecraft/client/renderer/entity/EntityRenderer");assertTrue(common.methods.stream().filter(m->m.name.equals("extractRenderState")).anyMatch(m->{for(var ins:m.instructions)if(ins instanceof org.objectweb.asm.tree.FieldInsnNode f&&f.getOpcode()==org.objectweb.asm.Opcodes.PUTFIELD&&f.name.equals("isInvisible"))return true;return false;}));
 }
}
