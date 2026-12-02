package dev.expertbridge.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.*;
import dev.expertbridge.api.Avatars;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(EntityRenderer.class)
abstract class AvatarNamePolicyMixin {
 @Inject(method="submitNameTag",at=@At("HEAD"),cancellable=true)
 private void bridge$namePolicy(EntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera,CallbackInfo ci){
  if(state instanceof AvatarRenderState avatar&&ClientAvatarRuntime.frame(avatar)!=null){if(AvatarNamePolicy.suppress(true,avatar.isInvisible,ClientAvatars.profile(avatar)))ci.cancel();}
 }
}
