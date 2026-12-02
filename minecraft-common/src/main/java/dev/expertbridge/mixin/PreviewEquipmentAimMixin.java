package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.expertbridge.client.PreviewAvatarState;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Local wrist alignment inside the native layer's push/pop, exclusively for detached GUI state. */
@Mixin(ItemInHandLayer.class)
public abstract class PreviewEquipmentAimMixin {
    @Inject(
            method = "submitArmWithItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/model/ArmedModel;translateToHand(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                            shift = At.Shift.AFTER))
    private void bridge$aimHeldItem(
            ArmedEntityRenderState state,
            ItemStackRenderState item,
            ItemStack stack,
            HumanoidArm arm,
            PoseStack poses,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo info) {
        if (!(state instanceof PreviewAvatarState preview)
                || preview.aim == null
                || preview.aim.weight() <= .001
                || preview.aimArm != arm) return;
        float angle = 80 * (float) preview.aim.weight();
        // Native hand transform starts at the shoulder. Rotate about the wrist, not that origin.
        // This aligns the ordinary handheld item's forward direction with the extended arm.
        poses.translate(0, .625, 0);
        poses.mulPose(Axis.XP.rotationDegrees(angle));
        poses.translate(0, -.625, 0);
        preview.itemAimCalls++;
        preview.itemWristDegrees = angle;
    }
}
