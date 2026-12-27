package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.Scenes;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(LivingEntityRenderer.class)
abstract class AvatarHook {
 @Inject(method="submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",at=@At("HEAD"),cancellable=true)
 private void cosmetics$death(LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera,CallbackInfo ci){
  if(state instanceof AvatarRenderState avatar&&Scenes.suppress(avatar)){
   float alpha=Scenes.arrivalShadow(avatar);
   if(alpha>=0&&alpha<1){
    if(alpha<.001f)avatar.shadowPieces.clear();
    else avatar.shadowPieces.replaceAll(piece->new EntityRenderState.ShadowPiece(piece.relativeX(),piece.relativeY(),piece.relativeZ(),piece.shapeBelow(),piece.alpha()*alpha));
   }
   ci.cancel();
  }
 }
}