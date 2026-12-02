package dev.expertbridge.mixin;

import dev.expertbridge.client.NativeVisualMesh;

import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.world.entity.Display;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DisplayRenderer.ItemDisplayRenderer.class)
public abstract class VisualMeshDisplayMixin {
    @Inject(
            method =
                    "extractRenderState(Lnet/minecraft/world/entity/Display$ItemDisplay;Lnet/minecraft/client/renderer/entity/state/ItemDisplayEntityRenderState;F)V",
            at = @At("RETURN"))
    private void bridge$consumerMesh(
            Display.ItemDisplay entity,
            ItemDisplayEntityRenderState state,
            float partial,
            CallbackInfo info) {
        NativeVisualMesh.extract(entity, state);
        dev.expertbridge.client.PlayerImprintRenderer.extract(entity,state,partial);
    }
}
