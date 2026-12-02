package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.client.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

/** Source replacement starts before native bed/shake/death/swim/flying transforms. Unadmitted,
 * native-appearance and spectator states remain entirely native. The entity superclass still
 * owns labels/leashes, while the dispatcher owns shadows outside this method. */
@Mixin(value=LivingEntityRenderer.class,priority=900)
abstract class AvatarBodySubmissionMixin extends EntityRenderer<LivingEntity,LivingEntityRenderState> {
 @Shadow protected EntityModel model;
 @Shadow @Final protected List<RenderLayer> layers;
 @Shadow protected abstract boolean shouldRenderLayers(LivingEntityRenderState state);
 protected AvatarBodySubmissionMixin(EntityRendererProvider.Context context){super(context);}

 @SuppressWarnings({"rawtypes","unchecked"})
 @Inject(method="submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",at=@At("HEAD"),cancellable=true)
 private void bridge$submitForeground(LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera,CallbackInfo ci){
  if(!(state instanceof AvatarRenderState avatar)||avatar.isSpectator)return;
  var frame=ClientAvatarRuntime.frame(avatar);if(frame==null)return;
  var nativeOffset=getRenderOffset(state);
  ClientAvatarRenderEvents.submit((LivingEntityRenderer<?,?,?>)(Object)this,state,poses,collector,camera,()->{
  if(!avatar.isInvisible){
   frame.transform().fromDispatcher(poses,nativeOffset,()->{
    ClientAvatarSubmission.submit(frame.skin(ClientAvatarFirstPerson.worldView(avatar)),poses,collector);
    if(shouldRenderLayers(state)&&!layers.isEmpty()){
     // Optional native features still require the original native model preparation. Frozen
     // replacement geometry and equipment never read the subsequently mutable native model.
     model.setupAnim(state);
     var profile=ClientAvatars.profile(avatar);
     boolean nativeFeatures=profile!=null&&profile.humanoid()!=null&&profile.humanoid().enabled(Avatars.Parameter.NATIVE_FEATURES);
     for(var layer:layers)if(layer instanceof ClientAvatarLayer||nativeFeatures)
      layer.submit(poses,collector,avatar.lightCoords,state,state.yRot,state.xRot);
    }
   });
  }
  // invokespecial EntityRenderer.submit, not a virtual call back to LivingEntityRenderer.
  },()->super.submit(state,poses,collector,camera));
  ci.cancel();
 }
}
