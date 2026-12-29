package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player override submits name and score directly, bypassing EntityRenderer's name method. */
@Mixin(AvatarRenderer.class)
abstract class AvatarPlayerNamePolicyMixin {
 @Inject(method="submitNameTag(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",at=@At("HEAD"),cancellable=true)
 private void bridge$playerNamePolicy(AvatarRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera,CallbackInfo ci){
  if(ClientLookNames.hide(state.id) || ClientAvatarRuntime.frame(state)!=null && AvatarNamePolicy.suppress(true,state.isInvisible,ClientAvatars.profile(state)))ci.cancel();
 }
}
