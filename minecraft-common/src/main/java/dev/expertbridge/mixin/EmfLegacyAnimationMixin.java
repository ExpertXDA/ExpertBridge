package dev.expertbridge.mixin;

import dev.expertbridge.client.EmfAnimationAdapter;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "traben.entity_model_features.models.parts.EMFModelPartVanilla", remap = false)
abstract class EmfLegacyAnimationMixin {
    @ModifyVariable(
            method = "receiveRootAnimationRunnable",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0,
            require = 0)
    private Runnable expertbridge$afterCem(Runnable original) {
        return EmfAnimationAdapter.legacyAnimation(this, original);
    }
}
