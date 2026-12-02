package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.expertbridge.client.AnimationModelPose;
import dev.expertbridge.client.ClientVisuals;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class HeldItemVisualMixin {
    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void bridge$replacement(
            LivingEntity entity,
            ItemStack item,
            ItemDisplayContext context,
            PoseStack poses,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci) {
        if ((context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                        || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND)
                && ClientVisuals.suppressHeld(entity, item)) {
            ClientVisuals.suppressionObserved(true);
            ci.cancel();
        }
    }

    @Redirect(
            method = "renderItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void bridge$animateFirstPersonItem(
            ItemStackRenderState item,
            PoseStack poses,
            SubmitNodeCollector collector,
            int light,
            int overlay,
            int outline,
            LivingEntity entity,
            ItemStack stack,
            ItemDisplayContext context) {
        HumanoidArm arm =
                switch (context) {
                    case FIRST_PERSON_LEFT_HAND -> HumanoidArm.LEFT;
                    case FIRST_PERSON_RIGHT_HAND -> HumanoidArm.RIGHT;
                    default -> null;
                };
        if (arm == null) {
            item.submit(poses, collector, light, overlay, outline);
            return;
        }
        poses.pushPose();
        try {
            AnimationModelPose.firstPersonItem(entity, arm, poses);
            item.submit(poses, collector, light, overlay, outline);
        } finally {
            poses.popPose();
        }
    }
}
