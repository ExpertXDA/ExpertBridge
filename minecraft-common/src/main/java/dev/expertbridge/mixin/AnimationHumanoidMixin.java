package dev.expertbridge.mixin;

import dev.expertbridge.client.AnimationModelPose;
import dev.expertbridge.client.VisualHeldPose;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.monster.zombie.AbstractZombieModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Players and zombies are composed at their subclass's final pose, exactly once. */
@Mixin(HumanoidModel.class)
abstract class AnimationHumanoidMixin {
    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("RETURN"))
    private void expertbridge$humanoid(HumanoidRenderState state, CallbackInfo ci) {
        var model = (HumanoidModel<?>) (Object) this;
        if (model instanceof PlayerModel) return;
        VisualHeldPose.pose(state, model);
        if (!(model instanceof AbstractZombieModel<?>)) AnimationModelPose.humanoid(model, state);
    }
}
