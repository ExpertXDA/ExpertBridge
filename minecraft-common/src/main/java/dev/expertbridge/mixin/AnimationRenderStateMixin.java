package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientAnimations;
import dev.expertbridge.client.ClientVisuals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.CameraRenderState;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class AnimationRenderStateMixin {
    @Unique private static final Set<LivingEntityRenderState> expertbridge$hiddenSpiritAvatars =
            Collections.newSetFromMap(new WeakHashMap<>());
    @Inject(
            method =
                    "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("RETURN"))
    private void expertbridge$extract(
            LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
        ClientAnimations.extract(entity, state);
        dev.expertbridge.client.ClientAvatars.extract(entity,state);
        if (ClientVisuals.suppressLocalSpiritAvatar(entity)) expertbridge$hiddenSpiritAvatars.add(state);
        else expertbridge$hiddenSpiritAvatars.remove(state);
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void expertbridge$hideSpiritAvatar(LivingEntityRenderState state, PoseStack pose,
            SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (expertbridge$hiddenSpiritAvatars.contains(state)) ci.cancel();
    }
}
