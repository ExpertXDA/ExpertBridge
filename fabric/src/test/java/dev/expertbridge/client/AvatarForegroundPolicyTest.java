package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** CPU-only policy/geometry and mapped-bytecode regressions. No game, renderer or GPU startup. */
class AvatarForegroundPolicyTest {
 private static final String CLIENT="dev/expertbridge/client/",MIXIN="dev/expertbridge/mixin/";
 private static final float EPS=2e-6f;
 private static AvatarForegroundTransform transform(float yaw,float scale,boolean crouch,boolean ordinary){
  return new AvatarForegroundTransform(new ClientAvatarRoot.Root(1_234_567.125,71.25,-2_345_678.875,yaw,scale),crouch,ordinary);
 }
 private static void matrixEquals(Matrix4fc expected,Matrix4fc actual){
  float[] a=expected.get(new float[16]),b=actual.get(new float[16]);for(int i=0;i<16;i++)assertEquals(a[i],b[i],EPS,"matrix["+i+"]");
 }
 @Test void everySourceSpaceUsesSameAuthoredYawScaleAndModelOrigin(){
  for(float yaw:new float[]{-175,0,37,180,719})for(float scale:new float[]{.05f,.90234375f,.9375f,1.7f,16})
   for(boolean crouch:new boolean[]{false,true})for(boolean ordinary:new boolean[]{false,true}){
    var t=transform(yaw,scale,crouch,ordinary);
    for(var space:AvatarForegroundTransform.Space.values()){
     double y=space==AvatarForegroundTransform.Space.WORLD?(crouch?-.125:0)+(crouch&&ordinary?-.1171875:0):space==AvatarForegroundTransform.Space.BONE_CAMERA&&crouch&&ordinary?-.1171875:0;
     var source=new PoseStack();source.translate(0,y,0);source.mulPose(new Quaternionf().rotationY((180-yaw)*(float)(java.lang.Math.PI/180)));source.scale(-scale,-scale,scale);source.translate(0,-1.501,0);
     var actual=new PoseStack();t.apply(actual,space);
     matrixEquals(source.last().pose(),actual.last().pose());matrixEquals(source.last().pose(),t.matrix(space));
     assertEquals(source.last().normal(),actual.last().normal());
    }
   }
 }
 @Test void exactCrouchAsymmetryIsPreservedRatherThanAccidentallyNormalized(){
  var ordinary=transform(37,1.7f,true,true);var scene=transform(37,1.7f,true,false);
  assertEquals(-.2421875,ordinary.offsetY(AvatarForegroundTransform.Space.WORLD));
  assertEquals(-.1171875,ordinary.offsetY(AvatarForegroundTransform.Space.BONE_CAMERA));
  assertEquals(-.125,scene.offsetY(AvatarForegroundTransform.Space.WORLD));
  for(var t:List.of(ordinary,scene)){
   assertEquals(0,t.offsetY(AvatarForegroundTransform.Space.CONTACT));assertEquals(0,t.offsetY(AvatarForegroundTransform.Space.FIRST_PERSON));
  }
  assertEquals(0,scene.offsetY(AvatarForegroundTransform.Space.BONE_CAMERA));
 }
 @Test void incomingDispatcherOffsetIsReplacedExactlyOnceAndParentPoseRestored(){
  for(float scale:new float[]{.90234375f,.9375f,2})for(boolean crouch:new boolean[]{false,true}){
   var t=transform(68,scale,crouch,true);var offset=new Vec3(0,crouch?-(scale/.9375f)/8:0,0);
   var poses=new PoseStack();poses.mulPose(new Quaternionf().rotationXYZ(.4f,-.5f,.1f));poses.translate(7.25,4.5,-1.75);
   var expected=new Matrix4f(poses.last().pose()).mul(t.matrix(AvatarForegroundTransform.Space.WORLD));poses.translate(offset.x,offset.y,offset.z);
   var saved=new Matrix4f(poses.last().pose());var normal=new Matrix3f(poses.last().normal());
   t.fromDispatcher(poses,offset,()->matrixEquals(expected,poses.last().pose()));matrixEquals(saved,poses.last().pose());assertEquals(normal,poses.last().normal());
   assertThrows(IllegalStateException.class,()->t.fromDispatcher(poses,offset,()->{throw new IllegalStateException("collector rejected");}));matrixEquals(saved,poses.last().pose());
  }
 }
 @Test void localRemoteAndFirstPersonShareSourceMatrixWhenSourceOffsetsAreZero(){
  for(float scale:new float[]{.90234375f,.9375f,1.75f}){
   var t=transform(-63,scale,false,true);var camera=new Quaternionf().rotationYXZ(.5f,.2f,-.1f);
   var expected=new Matrix4f().rotate(new Quaternionf(camera).conjugate()).translate(3.25f,-2.5f,1.75f).mul(t.matrix(AvatarForegroundTransform.Space.WORLD));
   var poses=new PoseStack();ClientAvatarFirstPerson.withWorldTransform(poses,camera,3.25,-2.5,1.75,-63,scale,()->matrixEquals(expected,poses.last().pose()));
   matrixEquals(t.matrix(AvatarForegroundTransform.Space.WORLD),t.matrix(AvatarForegroundTransform.Space.CONTACT));
   matrixEquals(t.matrix(AvatarForegroundTransform.Space.WORLD),t.matrix(AvatarForegroundTransform.Space.BONE_CAMERA));
  }
 }
 @Test void hurtAndUnhurtSkinHairAndAllDelayedViewsUseSourceDefaultOverlay(){
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.HAIR_ENABLED,1D),Avatars.RootAnchor.CENTER,0,"",1);
  var settings=AvatarRecipeInputs.settings(recipe,false);var model=ImportedHumanoidProfile.create(false);
  var texture=Identifier.fromNamespaceAndPath("test","source_skin");var delayed=new ArrayList<AvatarFrameSnapshot>();
  // Native hasRedOverlay true/false would select different input UVs. Replacement snapshots must
  // use neither mutable native state nor the old mesh overlay, even after another evaluation.
  for(boolean hasRedOverlay:new boolean[]{false,true}){
   int nativeOverlay=hasRedOverlay?3<<16:10<<16;
   var body=model.evaluate(settings,Map.of(),new BodyPhysics(),.5f,true,true,Set.of(),null,new HairFrameInput(15,2,.1,0,0,0),AvatarRecipeInputs.hair(recipe),15728880,nativeOverlay);
   for(var view:ClientAvatarFirstPerson.View.values()){
    var frame=ClientDeformableAvatarFrame.skin(body,texture,15728880,view);delayed.add(frame);
    assertEquals(10<<16,frame.overlay());assertEquals(15728880,frame.light());assertFalse(frame.passes().getFirst().vertices().isEmpty());
    assertEquals(AvatarFrameSnapshot.Material.SKIN_TRANSLUCENT,frame.passes().getFirst().material());
    if(view==ClientAvatarFirstPerson.View.WORLD){assertEquals(2,frame.passes().size());assertEquals(AvatarFrameSnapshot.Material.SKIN_CUTOUT_CULLED,frame.passes().get(1).material());}
    else assertEquals(1,frame.passes().size());
   }
  }
  for(var frame:delayed){assertEquals(10<<16,frame.overlay());assertThrows(UnsupportedOperationException.class,()->frame.passes().clear());assertThrows(UnsupportedOperationException.class,()->frame.passes().getFirst().vertices().clear());}
  for(int i=0;i<4;i++)assertEquals(delayed.get(i),delayed.get(i+4));
 }
 @Test void mappedHookIsBeforeNativeTransformsAndCallsOnlyTheEntitySuperclassOnce() throws Exception {
  var mixin=read(MIXIN+"AvatarBodySubmissionMixin");var hook=method(mixin,"bridge$submitForeground");
  var target=read("net/minecraft/client/renderer/entity/LivingEntityRenderer");
  String desc="(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V";
  assertTrue(target.methods.stream().anyMatch(m->m.name.equals("submit")&&m.desc.equals(desc)));
  assertEquals("net/minecraft/client/renderer/entity/EntityRenderer",mixin.superName);assertEquals(mixin.superName,target.superName);
  for(var f:mixin.fields)if(Set.of("model","layers").contains(f.name))assertTrue(target.fields.stream().anyMatch(nativeField->nativeField.name.equals(f.name)&&nativeField.desc.equals(f.desc)));
  var shadow=method(mixin,"shouldRenderLayers");assertTrue(target.methods.stream().anyMatch(m->m.name.equals(shadow.name)&&m.desc.equals(shadow.desc)));
  var parent=read(mixin.superName);var parentSubmit=parent.methods.stream().filter(m->m.name.equals("submit")&&m.desc.startsWith("(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;")).findFirst().orElseThrow();
  assertFalse(calls(parentSubmit).stream().anyMatch(c->c.name.equals("submit")));
  assertTrue(calls(parentSubmit).stream().anyMatch(c->c.name.equals("submitNameTag")));
  var annotations=hook.visibleAnnotations==null?hook.invisibleAnnotations:hook.visibleAnnotations;
  var inject=annotations.stream().filter(a->a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
  assertTrue(inject.values.toString().contains(desc));
  var at=(List<?>)inject.values.get(inject.values.indexOf("at")+1);assertTrue(((AnnotationNode)at.getFirst()).values.contains("HEAD"));
  var calls=mixin.methods.stream().flatMap(m->calls(m).stream()).toList();assertEquals(1,calls.stream().filter(c->c.getOpcode()==Opcodes.INVOKESPECIAL&&c.owner.equals(mixin.superName)&&c.name.equals("submit")).count());
  assertFalse(calls.stream().anyMatch(c->c.name.equals("setupRotations")||c.name.equals("scale")||c.name.equals("submitModel")));
  assertTrue(mixin.methods.stream().flatMap(m->calls(m).stream()).anyMatch(c->c.name.equals("setupAnim")));
 }
 @Test void allNativeNonstandardFlagsAndBedDirectionsAreStructurallyExcludedNotZeroed() throws Exception {
  var flags=Set.of("bedOrientation","eyeHeight","pose","isFullyFrozen","isUpsideDown","deathTime","isAutoSpinAttack","isFallFlying","fallFlyingTimeInTicks","shouldApplyFlyingYRot","flyingYRot","swimAmount","isVisuallySwimming","isInWater","ageScale","isBaby","isPassenger");
  // Structural proof covers every value/direction, rather than exercising a few branch values:
  // neither the source transform nor replacement hook reads or mutates these native fields.
  for(var name:List.of(CLIENT+"AvatarForegroundTransform",MIXIN+"AvatarBodySubmissionMixin"))for(var m:read(name).methods)for(var ins:m.instructions){
   if(ins instanceof FieldInsnNode f)assertFalse(flags.contains(f.name),name+" reads/writes "+f.name);
  }
  var runtime=read(CLIENT+"ClientAvatarRuntime");assertFalse(runtime.methods.stream().flatMap(m->calls(m).stream()).anyMatch(c->c.name.equals("getOverlayCoords")));
  var bones=method(read(CLIENT+"NativeBones"),"imported");assertFalse(calls(bones).stream().anyMatch(c->Set.of("bridge$rotations","bridge$scale","getRenderOffset").contains(c.name)));
 }
 @Test void hairHasSeparateCulledMappingWhileGenericAndEquipmentMaterialsStayNative() throws Exception {
  var calls=read(CLIENT+"ClientAvatarSubmission").methods.stream().flatMap(m->calls(m).stream()).toList();
  assertTrue(calls.stream().anyMatch(c->c.name.equals("entityCutout")));assertTrue(calls.stream().anyMatch(c->c.name.equals("entityCutoutNoCull")));
  assertEquals(AvatarFrameSnapshot.Material.SKIN_CUTOUT,new AvatarFrameSnapshot.Pass(List.of()).material());
  var equipment=read(CLIENT+"ClientAvatarEquipment");assertTrue(calls(method(equipment,"submit")).stream().anyMatch(c->c.owner.endsWith("EquipmentLayerRenderer")&&c.name.equals("renderLayers")));
  assertFalse(equipment.methods.stream().flatMap(m->calls(m).stream()).anyMatch(c->c.name.equals("sourceOverlay")));
 }
 private static ClassNode read(String name) throws IOException {var c=new ClassNode();try(var in=AvatarForegroundPolicyTest.class.getClassLoader().getResourceAsStream(name+".class")){assertNotNull(in,name);new ClassReader(in).accept(c,0);}return c;}
 private static MethodNode method(ClassNode c,String name){return c.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();}
 private static List<MethodInsnNode> calls(MethodNode m){var result=new ArrayList<MethodInsnNode>();for(var i:m.instructions)if(i instanceof MethodInsnNode c)result.add(c);return result;}
}
