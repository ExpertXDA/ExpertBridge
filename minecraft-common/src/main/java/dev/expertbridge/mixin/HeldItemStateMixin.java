package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientVisuals;

import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.LivingEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Extracted render data only. Actual stacks/slots/pose and network state are never written. */
@Mixin(ArmedEntityRenderState.class)
public abstract class HeldItemStateMixin {
    @Inject(method = "extractArmedEntityRenderState", at = @At("RETURN"))
    private static void bridge$replacement(
            LivingEntity entity,
            ArmedEntityRenderState state,
            ItemModelResolver resolver,
            float partial,
            CallbackInfo ci) {
        dev.expertbridge.client.VisualHeldPose.extract(entity, state);
        if (dev.expertbridge.client.VisualHeldPose.weight(entity) > .001f) {
            state.rightHandItemState.clear();
            state.leftHandItemState.clear();
            state.rightHandItemStack = net.minecraft.world.item.ItemStack.EMPTY;
            state.leftHandItemStack = net.minecraft.world.item.ItemStack.EMPTY;
            return;
        }
        if (ClientVisuals.suppressHeld(entity, state.rightHandItemStack)) {
            ClientVisuals.suppressionObserved(false);
            state.rightHandItemState.clear();
            state.rightHandItemStack = net.minecraft.world.item.ItemStack.EMPTY;
        }
        if (ClientVisuals.suppressHeld(entity, state.leftHandItemStack)) {
            ClientVisuals.suppressionObserved(false);
            state.leftHandItemState.clear();
            state.leftHandItemStack = net.minecraft.world.item.ItemStack.EMPTY;
        }
    }
}
