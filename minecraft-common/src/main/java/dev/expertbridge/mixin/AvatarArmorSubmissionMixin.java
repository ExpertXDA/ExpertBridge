package dev.expertbridge.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.ClientAvatarRuntime;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(HumanoidArmorLayer.class)
abstract class AvatarArmorSubmissionMixin {
 @Inject(method="submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",at=@At("HEAD"),cancellable=true)
 private void bridge$replaceArmor(PoseStack poses,SubmitNodeCollector collector,int light,HumanoidRenderState state,float yaw,float pitch,CallbackInfo ci){if(state instanceof AvatarRenderState avatar&&ClientAvatarRuntime.frame(avatar)!=null)ci.cancel();}
}
