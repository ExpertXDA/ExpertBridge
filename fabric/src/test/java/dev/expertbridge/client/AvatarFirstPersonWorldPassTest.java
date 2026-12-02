package dev.expertbridge.client;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.model.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.InteractionHand;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AvatarFirstPersonWorldPassTest {
 @Test void localFirstPersonMasksWorldPassEvenWithDetachedCamera(){
  assertEquals(ClientAvatarFirstPerson.View.BODY,ClientAvatarFirstPerson.worldView(true,true));
  assertEquals(ClientAvatarFirstPerson.View.WORLD,ClientAvatarFirstPerson.worldView(false,true));
  assertEquals(ClientAvatarFirstPerson.View.WORLD,ClientAvatarFirstPerson.worldView(true,false));
  assertEquals(ClientAvatarFirstPerson.View.WORLD,ClientAvatarFirstPerson.worldView(false,false));
 }
 @Test void detachedWorldBodyOwnsSubmissionButBothVanillaHandsRemainCancelled(){
  for(var hand:InteractionHand.values()){
   var plan=ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.BODY,hand,HumanoidArm.RIGHT,true,true,true);
   assertTrue(plan.cancelVanilla());assertFalse(plan.submitFrame());
  }
  assertTrue(ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.BODY,InteractionHand.MAIN_HAND,HumanoidArm.RIGHT,true,true,false).submitFrame());
  assertTrue(ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.LEFT_ARM,InteractionHand.MAIN_HAND,HumanoidArm.LEFT,true,true,true).submitFrame());
 }
 @Test void worldFirstPersonArmorDropsOnlyHelmetAndPreservesBodySlots(){
  var rig=new RigPoseAssembler(false).assemble(Map.of(),RootPivot.CENTER,0,0,0,new ModelShapeData());
  var original=new ClientAvatarEquipment.ArmorPose(rig,Set.of(),null,null,true);
  var masked=new ClientAvatarFirstPerson.Mask(ClientAvatarFirstPerson.worldView(true,true),Set.of()).apply(original);
  assertEquals(48,ClientAvatarEquipment.geometry(original,EquipmentSlot.HEAD,ClientAvatarEquipment.Mode.FULL).size());
  assertTrue(ClientAvatarEquipment.geometry(masked,EquipmentSlot.HEAD,ClientAvatarEquipment.Mode.FULL).isEmpty());
  for(var slot:List.of(EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))assertEquals(ClientAvatarEquipment.geometry(original,slot,ClientAvatarEquipment.Mode.FULL),ClientAvatarEquipment.geometry(masked,slot,ClientAvatarEquipment.Mode.FULL));
  assertTrue(original.visible(NpcBone.HEAD));
 }
 @Test void headlessSkinViewIsFrozenAndDoesNotModifyRemoteWorldGeometry(){
  var profile=ImportedHumanoidProfile.create(false);var settings=new ImportedHumanoidProfile.Settings(false,new BreastData(),new ModelShapeData(),RootPivot.CENTER,0,0,0);
  var frame=profile.evaluate(settings,Map.of(),new BodyPhysics(),.5f,true,true,Set.of(),null,null,null,0,0);
  assertEquals(728,frame.body().vertices().size());assertEquals(680,frame.firstPersonBody().vertices().size());
  assertEquals(728,frame.body().vertices().size());assertFalse(frame.hidden().contains("head"));
 }
}
