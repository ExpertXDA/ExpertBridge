package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.expertbridge.client.AnimationModelPose;

import net.minecraft.client.model.effects.SpearAnimations;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ItemInHandLayer.class)
abstract class AnimationItemInHandLayerMixin {
    @Redirect(
            method = "submitArmWithItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/model/effects/SpearAnimations;thirdPersonAttackItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void expertbridge$vanillaStab(ArmedEntityRenderState state, PoseStack pose) {
        // This call is already restricted to the main arm and the vanilla STAB overlay.
        if (!AnimationModelPose.replacesItemRotation(state, state.mainArm)) {
            SpearAnimations.thirdPersonAttackItem(state, pose);
        }
    }
}
