package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.expertbridge.client.AnimationModelPose;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.HumanoidArm;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class AnimationHandMixin {
    @Inject(
            method =
                    "translateToHand(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("RETURN"))
    private void expertbridge$bendHand(
            HumanoidRenderState state, HumanoidArm arm, PoseStack pose, CallbackInfo ci) {
        AnimationModelPose.hand((HumanoidModel<?>) (Object) this, state, arm, pose);
    }
}

@Mixin(PlayerModel.class)
abstract class AnimationPlayerHandMixin {
    @Inject(
            method =
                    "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("RETURN"))
    private void expertbridge$bendHand(
            AvatarRenderState state, HumanoidArm arm, PoseStack pose, CallbackInfo ci) {
        AnimationModelPose.hand((HumanoidModel<?>) (Object) this, state, arm, pose);
    }
}
