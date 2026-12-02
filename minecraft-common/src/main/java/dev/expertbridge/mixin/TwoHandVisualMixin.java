package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.expertbridge.client.VisualHeldPose;

import net.minecraft.client.player.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class TwoHandVisualMixin {
    @Invoker("renderMapHand")
    protected abstract void bridge$nativeSkinHand(
            PoseStack poses, SubmitNodeCollector collector, int light, HumanoidArm arm);

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void bridge$holdBoth(
            AbstractClientPlayer player,
            float partial,
            float pitch,
            InteractionHand hand,
            float swing,
            ItemStack stack,
            float equip,
            PoseStack poses,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo info) {
        if (VisualHeldPose.weight(player) > .001f) info.cancel();
    }

    @Inject(
            method = "renderHandsWithItems",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/renderer/GameRenderer;getFeatureRenderDispatcher()Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;"))
    private void bridge$twoNativeHands(
            float partial,
            PoseStack poses,
            SubmitNodeCollector collector,
            LocalPlayer player,
            int light,
            CallbackInfo info) {
        if(dev.expertbridge.client.ClientAvatarRuntime.frame(player.getUUID())!=null)return;
        float weight = VisualHeldPose.weight(player);
        if (weight <= .001f || player.isInvisible()) return;
        // Native map hands require this outer quarter-turn before their internal 92-degree turn.
        // The two endpoints meet the near corners of a .37-block consumer prop below the crosshair.
        for (var arm : HumanoidArm.values()) {
            poses.pushPose();
            poses.translate(0, -.28 - (1 - weight) * .55, -1);
            poses.mulPose(Axis.XP.rotationDegrees(-78));
            poses.mulPose(Axis.YP.rotationDegrees(90));
            poses.scale(.6f, .6f, .6f);
            bridge$nativeSkinHand(poses, collector, light, arm);
            VisualHeldPose.handDrawn();
            poses.popPose();
        }
    }
}
