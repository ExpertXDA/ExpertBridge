package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderer.class)
interface EntityNameTagInvoker {
    @Invoker("submitNameTag")
    void bridge$submitNameTag(EntityRenderState state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera);
}
