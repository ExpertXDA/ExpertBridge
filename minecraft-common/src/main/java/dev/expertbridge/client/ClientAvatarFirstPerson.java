package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import java.util.*;

/** First-person submission adapter, not an animation owner. The final Bridge frame is prepared once
 * with the selected visibility mask; this class never evaluates animation or edits native bones. */
public final class ClientAvatarFirstPerson {
 private ClientAvatarFirstPerson() {}
 public enum View { WORLD, BODY, LEFT_ARM, RIGHT_ARM }
 /** Original AvatarRenderer.render hides the local head in the world pass by the selected
  * perspective, not Camera.detached. The detached camera is how that local body becomes visible. */
 public static View worldView(boolean localActor,boolean firstPerson){return localActor&&firstPerson?View.BODY:View.WORLD;}
 public static View worldView(net.minecraft.client.renderer.entity.state.AvatarRenderState state){
  return worldView(ClientAvatars.isLocalActor(state),net.minecraft.client.Minecraft.getInstance().options.getCameraType().isFirstPerson());
 }

 /** Decide once for the entire frame, including armor/hair/picking. Ancestors remain visible for
  * arm-only rendering; their geometry must be filtered with includes() rather than hidden. */
 public record Mask(View view, Set<String> hidden) {
  public Mask { Objects.requireNonNull(view);var h=new HashSet<>(hidden);if(view!=View.WORLD)h.add("head");hidden=Set.copyOf(h); }
  public boolean includes(String bone) {
   if(hidden.contains(bone)||hidden.contains("root"))return false;
   if(view==View.WORLD)return true;
   if(bone.equals("head")||bone.equals("hat")||bone.equals("hair"))return false;
   if(view==View.BODY)return true;
   return view==View.LEFT_ARM?(bone.equals("left_arm")||bone.equals("left_forearm")||bone.equals("left_sleeve")):
       (bone.equals("right_arm")||bone.equals("right_forearm")||bone.equals("right_sleeve"));
  }
  public ClientAvatarEquipment.Mode armorMode(){return switch(view){case WORLD,BODY->ClientAvatarEquipment.Mode.FULL;case LEFT_ARM->ClientAvatarEquipment.Mode.LEFT_ARM;case RIGHT_ARM->ClientAvatarEquipment.Mode.RIGHT_ARM;};}
  public ClientAvatarEquipment.ArmorPose apply(ClientAvatarEquipment.ArmorPose pose) {
   var h=new HashSet<>(pose.hidden());h.addAll(hidden);
   return new ClientAvatarEquipment.ArmorPose(pose.rig(),h,pose.rightBreast(),pose.leftBreast(),pose.rootVisible());
  }
 }
 /** In the original together-walk path only the joined arm replaces vanilla. Submission happens
  * once at the main-hand event even when the shown joined arm is the player's off hand. */
 public record HandPlan(boolean cancelVanilla,boolean submitFrame) {}
 public static HandPlan plan(View view,InteractionHand hand,HumanoidArm mainArm,boolean frameReady,boolean visible) {return plan(view,hand,mainArm,frameReady,visible,false);}
 public static HandPlan plan(View view,InteractionHand hand,HumanoidArm mainArm,boolean frameReady,boolean visible,boolean bodyInWorldPass) {
  if(!frameReady||!visible||view==View.WORLD)return new HandPlan(false,false);
  HumanoidArm shown=hand==InteractionHand.MAIN_HAND?mainArm:mainArm.getOpposite();
  boolean cancel=view==View.BODY||(view==View.LEFT_ARM?shown==HumanoidArm.LEFT:shown==HumanoidArm.RIGHT);
  return new HandPlan(cancel,hand==InteractionHand.MAIN_HAND&&!(view==View.BODY&&bodyInWorldPass));
 }
 /** The caller must provide geometry already filtered by mask from the same final-pose snapshot.
  * Holding the frame object pins immutable geometry while collector execution is deferred. */
 public record Frame(AvatarFrameSnapshot skin,ClientAvatarEquipment.ArmorPose armor,
                     ClientAvatarEquipment.Equipment equipment,Mask mask,long generation) {
  public Frame {Objects.requireNonNull(skin);Objects.requireNonNull(armor);Objects.requireNonNull(equipment);Objects.requireNonNull(mask);if(generation<0)throw new IllegalArgumentException("Frame generation");}
 }
 public static void submit(Frame frame,EquipmentLayerRenderer equipmentRenderer,PoseStack poses,
                           SubmitNodeCollector collector,Quaternionfc cameraRotation,double dx,double dy,double dz,
                           float bodyYaw,float scale,int outline) {
  withWorldTransform(poses,cameraRotation,dx,dy,dz,bodyYaw,scale,()->{
   var skin=frame.skin();
   ClientAvatarSubmission.submit(skin,poses,collector);
   ClientAvatarEquipment.submit(equipmentRenderer,poses,collector,frame.mask().apply(frame.armor()),frame.equipment(),frame.mask().armorMode(),skin.skin(),skin.light(),outline);
  });
 }
 static void withWorldTransform(PoseStack poses,Quaternionfc cameraRotation,double dx,double dy,double dz,float bodyYaw,float scale,Runnable submit) {
  if(!Float.isFinite(scale)||scale<=0||!Double.isFinite(dx)||!Double.isFinite(dy)||!Double.isFinite(dz)||!Float.isFinite(bodyYaw))throw new IllegalArgumentException("First-person transform");
  poses.pushPose();
  try {
   // AvatarRenderer.walkHand/worldTransform: camera-relative world arm, not a screen-space hand.
   poses.mulPose(new Quaternionf(cameraRotation).conjugate());poses.translate(dx,dy,dz);
   new AvatarForegroundTransform(new ClientAvatarRoot.Root(0,0,0,bodyYaw,scale),false,false).apply(poses,AvatarForegroundTransform.Space.FIRST_PERSON);
   submit.run();
  } finally { poses.popPose(); }
 }
}
