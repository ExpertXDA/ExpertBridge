package dev.expertbridge.client;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Avatars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.InteractionHand;
/** Explicit recipe hand policy. No camera lease can implicitly select an avatar or scene. */
public final class ClientAvatarHands {
 private static EquipmentLayerRenderer equipment;
 private ClientAvatarHands(){}
 public static void equipment(EquipmentLayerRenderer value){equipment=value;}
 @SuppressWarnings({"rawtypes","unchecked"})
 public static boolean submit(AbstractClientPlayer actor,float partial,InteractionHand hand,PoseStack poses,SubmitNodeCollector collector){
  if(equipment==null)return false;
  var minecraft=Minecraft.getInstance();EntityRenderer renderer=minecraft.getEntityRenderDispatcher().getRenderer(actor);
  if(!(renderer.createRenderState(actor,partial) instanceof AvatarRenderState state))return false;
  var profile=ClientAvatars.profile(state);var frame=ClientAvatarRuntime.frame(state);
  if(profile==null||profile.humanoid()==null||frame==null)return false;
  int policy=(int)profile.humanoid().value(Avatars.Parameter.FIRST_PERSON_VIEW);
  var view=switch(policy){case 1->ClientAvatarFirstPerson.View.BODY;case 2->ClientAvatarFirstPerson.View.LEFT_ARM;case 3->ClientAvatarFirstPerson.View.RIGHT_ARM;default->ClientAvatarFirstPerson.View.WORLD;};
  if(view==ClientAvatarFirstPerson.View.BODY&&ClientCameras.awaitingFirstPersonFrame())return false;
  var camera=minecraft.gameRenderer.getMainCamera();
  boolean bodyInWorldPass=camera.isDetached()&&camera.entity()==actor&&minecraft.options.getCameraType().isFirstPerson();
  var plan=ClientAvatarFirstPerson.plan(view,hand,actor.getMainArm(),true,!actor.isInvisible(),bodyInWorldPass);
  if(plan.submitFrame()){
   var root=frame.transform().root();var position=new net.minecraft.world.phys.Vec3(root.worldX(),root.worldY(),root.worldZ()).subtract(camera.position());
   ClientAvatarFirstPerson.submit(frame.firstPerson(view),equipment,poses,collector,camera.rotation(),position.x,position.y,position.z,root.yaw(),root.scale(),0);
  }
  return plan.cancelVanilla();
 }
}
