package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.expertbridge.client.ClientVisuals;
import dev.expertbridge.client.WorldRenderStates;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

@Mixin(EntityRenderDispatcher.class)
abstract class CustomMobBodyMixin {
    @Unique private final Map<EntityRenderState, UUID> bridge$mobSources = new WeakHashMap<>();

    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void bridge$rememberMob(Entity entity, float partial, CallbackInfoReturnable<EntityRenderState> cir) {
        if (ClientVisuals.replacesMobBody(entity.getUUID()))
            bridge$mobSources.put(cir.getReturnValue(), entity.getUUID());
        else if (!bridge$mobSources.isEmpty())
            bridge$mobSources.remove(cir.getReturnValue());
    }

    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V"))
    private void bridge$replaceBody(EntityRenderer<?, ?> renderer, EntityRenderState state, PoseStack poses,
                                    SubmitNodeCollector collector, CameraRenderState camera, Operation<Void> vanilla) {
        if (!ClientVisuals.hasRenderedMobBodies() || !ClientVisuals.suppressMobBody(bridge$mobSources.get(state))) {
            boolean managedItem = WorldRenderStates.beginItemSubmission(state);
            try {
                vanilla.call(renderer, state, poses, collector, camera);
            } finally {
                if (managedItem) WorldRenderStates.endItemSubmission();
            }
            return;
        }
        // Keep the generic entity submissions for renderers like EnderDragonRenderer too.
        if (state.leashStates != null)
            for (var leash : state.leashStates) collector.submitLeash(poses, leash);
        ((EntityNameTagInvoker) renderer).bridge$submitNameTag(state, poses, collector, camera);
    }
}
