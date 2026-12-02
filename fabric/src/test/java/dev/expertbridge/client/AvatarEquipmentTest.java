package dev.expertbridge.client;

import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.model.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AvatarEquipmentTest {
 private static ClientAvatarEquipment.ArmorPose pose(Set<String> hidden,boolean cover) {
  var rig=new RigPoseAssembler(false).assemble(Map.of(),RootPivot.CENTER,0,0,0,new ModelShapeData());
  return new ClientAvatarEquipment.ArmorPose(rig,hidden,cover?MeshFrame.identity():null,cover?MeshFrame.identity():null,true);
 }
 @Test void originalSplitPiecesAndSlotMasks() {
  var p=pose(Set.of(),false);
  assertEquals(48,ClientAvatarEquipment.geometry(p,EquipmentSlot.HEAD,ClientAvatarEquipment.Mode.FULL).size());
  assertEquals(192,ClientAvatarEquipment.geometry(p,EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.FULL).size());
  assertEquals(192,ClientAvatarEquipment.geometry(p,EquipmentSlot.LEGS,ClientAvatarEquipment.Mode.FULL).size());
  assertEquals(144,ClientAvatarEquipment.geometry(p,EquipmentSlot.FEET,ClientAvatarEquipment.Mode.FULL).size());
  assertEquals(72,ClientAvatarEquipment.geometry(p,EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.LEFT_ARM).size());
  assertTrue(ClientAvatarEquipment.geometry(p,EquipmentSlot.LEGS,ClientAvatarEquipment.Mode.LEFT_ARM).isEmpty());
 }
 @Test void originalCoverPaddingAndSkinUvDomain() {
  var v=ClientAvatarEquipment.geometry(pose(Set.of(),true),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.COVER);
  assertEquals(48,v.size());
  assertEquals(-4.4f/16,v.stream().map(ClientAvatarEquipment.Vertex::x).min(Float::compare).orElseThrow(),.00001f);
  assertEquals(4.42f/16,v.stream().map(ClientAvatarEquipment.Vertex::x).max(Float::compare).orElseThrow(),.00001f);
  assertEquals(42f/64,v.getFirst().v(),.00001f);
  assertEquals(24,ClientAvatarEquipment.geometry(pose(Set.of("left_breast"),true),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.COVER).size());
 }
 @Test void ancestorVisibilitySuppressesBodyNotIndependentLegs() {
  var p=pose(Set.of("body"),true);
  assertTrue(ClientAvatarEquipment.geometry(p,EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.FULL).isEmpty());
  assertTrue(ClientAvatarEquipment.geometry(p,EquipmentSlot.HEAD,ClientAvatarEquipment.Mode.FULL).isEmpty());
  assertEquals(144,ClientAvatarEquipment.geometry(p,EquipmentSlot.FEET,ClientAvatarEquipment.Mode.FULL).size());
  assertEquals(24,ClientAvatarEquipment.geometry(pose(Set.of("left_forearm"),false),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.LEFT_ARM).size());
 }
 @Test void poseMutationCannotChangeAlreadyBakedEquipment() {
  var transform=new BoneTransform();transform.rx=-90;
  var rig=new RigPoseAssembler(false).assemble(Map.of("left_forearm",transform),RootPivot.CENTER,0,0,0,new ModelShapeData());
  var p=new ClientAvatarEquipment.ArmorPose(rig,Set.of(),null,null,true);
  var baked=ClientAvatarEquipment.geometry(p,EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.LEFT_ARM);
  var before=List.copyOf(baked);transform.rx=0;
  assertEquals(before,baked);assertThrows(UnsupportedOperationException.class,()->baked.clear());
  for(var v:baked){assertTrue(Float.isFinite(v.x()));assertEquals(1,Math.sqrt(v.nx()*v.nx()+v.ny()*v.ny()+v.nz()*v.nz()),.00001);}
  assertNotEquals(ClientAvatarEquipment.geometry(pose(Set.of(),false),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.LEFT_ARM),baked);
 }
 @Test void masksRetainArmAncestorsAndHideHeadHairInFirstPerson() {
  var mask=new ClientAvatarFirstPerson.Mask(ClientAvatarFirstPerson.View.LEFT_ARM,Set.of());
  assertTrue(mask.includes("left_forearm"));assertFalse(mask.includes("right_arm"));assertFalse(mask.includes("body"));assertFalse(mask.includes("hair"));
  var applied=mask.apply(pose(Set.of(),true));assertTrue(applied.visible(NpcBone.LEFT_FOREARM));assertFalse(applied.visible(NpcBone.HEAD));
  assertTrue(new ClientAvatarFirstPerson.Mask(ClientAvatarFirstPerson.View.BODY,Set.of()).includes("right_leg"));
 }
 @Test void leftHandedPlayerCancelsAnatomicalHandAndDrawsOnlyOnce() {
  var first=ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.RIGHT_ARM,InteractionHand.MAIN_HAND,HumanoidArm.LEFT,true,true);
  var second=ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.RIGHT_ARM,InteractionHand.OFF_HAND,HumanoidArm.LEFT,true,true);
  assertFalse(first.cancelVanilla());assertTrue(first.submitFrame());assertTrue(second.cancelVanilla());assertFalse(second.submitFrame());
  assertEquals(new ClientAvatarFirstPerson.HandPlan(false,false),ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.BODY,InteractionHand.MAIN_HAND,HumanoidArm.RIGHT,false,true));
  assertFalse(ClientAvatarFirstPerson.plan(ClientAvatarFirstPerson.View.BODY,InteractionHand.MAIN_HAND,HumanoidArm.RIGHT,true,false).cancelVanilla());
 }
 @Test void nativeModelDeferredRenderingUsesCopiedVerticesAndMaterialTint() {
  var vertices=new ArrayList<>(ClientAvatarEquipment.geometry(pose(Set.of(),false),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.LEFT_ARM));
  var expected=List.copyOf(vertices);var model=ClientAvatarEquipment.snapshotModel(vertices);vertices.clear();
  var output=new Capture();var matrices=new com.mojang.blaze3d.vertex.PoseStack();matrices.translate(2,3,4);
  model.renderToBuffer(matrices,output,0x00f000f0,0x000a000b,0xff12ab34);
  assertEquals(expected.size(),output.positions.size());assertEquals(0xff12ab34,output.color);
  assertEquals(expected.getFirst().x()+2,output.positions.getFirst()[0],.00001f);
  assertEquals(expected.getFirst().y()+3,output.positions.getFirst()[1],.00001f);
  assertEquals(expected.getFirst().z()+4,output.positions.getFirst()[2],.00001f);
  assertEquals(0x00f000f0,output.light);assertEquals(0x000a000b,output.overlay);
 }
 @Test void firstPersonPoseStackRestoredEvenWhenSubmissionFails() {
  var stack=new com.mojang.blaze3d.vertex.PoseStack();stack.translate(1,2,3);
  var before=new org.joml.Matrix4f(stack.last().pose());
  assertThrows(IllegalStateException.class,()->ClientAvatarFirstPerson.withWorldTransform(stack,new org.joml.Quaternionf(),4,5,6,90,.9375f,()->{throw new IllegalStateException("queue rejected");}));
  assertEquals(before,stack.last().pose());
 }
 private static final class Capture implements com.mojang.blaze3d.vertex.VertexConsumer {
  final List<float[]> positions=new ArrayList<>();int color,light,overlay;
  public Capture addVertex(float x,float y,float z){positions.add(new float[]{x,y,z});return this;}
  public Capture setColor(int r,int g,int b,int a){color=(a<<24)|(r<<16)|(g<<8)|b;return this;}
  public Capture setColor(int rgba){color=rgba;return this;}
  public Capture setUv(float u,float v){return this;}
  public Capture setUv1(int u,int v){overlay=(v<<16)|u;return this;}
  public Capture setUv2(int u,int v){light=(v<<16)|u;return this;}
  public Capture setNormal(float x,float y,float z){return this;}
  public Capture setLineWidth(float width){return this;}
 }
}
