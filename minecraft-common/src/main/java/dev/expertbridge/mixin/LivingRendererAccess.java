package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntityRenderer.class)
public interface LivingRendererAccess {
    @Invoker("addLayer")
    boolean bridge$addLayer(net.minecraft.client.renderer.entity.layers.RenderLayer layer);

    @Invoker("setupRotations")
    void bridge$rotations(
            LivingEntityRenderState state, PoseStack stack, float bodyRotation, float scale);

    @Invoker("scale")
    void bridge$scale(LivingEntityRenderState state, PoseStack stack);
}
