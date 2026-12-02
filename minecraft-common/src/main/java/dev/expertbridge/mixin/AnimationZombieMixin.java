package dev.expertbridge.mixin;

import dev.expertbridge.client.AnimationModelPose;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.monster.zombie.AbstractZombieModel;
import net.minecraft.client.renderer.entity.state.ZombieRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractZombieModel.class)
abstract class AnimationZombieMixin {
    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/ZombieRenderState;)V",
            at = @At("RETURN"))
    private void expertbridge$pose(ZombieRenderState state, CallbackInfo ci) {
        AnimationModelPose.humanoid((HumanoidModel<?>) (Object) this, state);
    }
}
