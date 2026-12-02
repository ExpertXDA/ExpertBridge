package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.expertbridge.client.AnimationModelPose;
import dev.expertbridge.client.ClientAnimations;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WingsLayer.class)
abstract class AnimationWingsMixin<S extends HumanoidRenderState, M extends EntityModel<S>>
        extends RenderLayer<S, M> {
    private AnimationWingsMixin(RenderLayerParent<S, M> parent) {
        super(parent);
    }

    @Inject(
            method =
                    "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void expertbridge$wingSocket(
            PoseStack pose,
            SubmitNodeCollector nodes,
            int light,
            S state,
            float yaw,
            float pitch,
            CallbackInfo ci) {
        if (!ClientAnimations.samples(state).isEmpty()
                && getParentModel() instanceof HumanoidModel<?> model)
            AnimationModelPose.wings(model, pose);
    }
}
