package dev.expertbridge.mixin;

import dev.expertbridge.client.AnimationModelPose;
import dev.expertbridge.client.ClientAnimations;

import net.minecraft.client.model.animal.wolf.WolfModel;
import net.minecraft.client.renderer.entity.state.WolfRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WolfModel.class)
abstract class AnimationWolfMixin {
    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/WolfRenderState;)V",
            at = @At("RETURN"))
    private void expertbridge$pose(WolfRenderState state, CallbackInfo ci) {
        if (ClientAnimations.samples(state).isEmpty()) return;
        AnimationModelPose.wolf(((WolfModel) (Object) this).root().createPartLookup(), state);
    }
}
