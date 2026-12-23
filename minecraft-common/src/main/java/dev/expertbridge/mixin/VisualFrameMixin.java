package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.expertbridge.client.ClientBlockModels;
import dev.expertbridge.client.ClientMultimediaVideo;
import dev.expertbridge.client.ClientVisuals;
import dev.expertbridge.client.WorldRenderStates;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class VisualFrameMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void bridge$presentVideo(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        ClientMultimediaVideo.present(Minecraft.getInstance());
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void bridge$captureVideo(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        if (renderLevel) ClientMultimediaVideo.captureGame(Minecraft.getInstance());
    }

    // HELD: a camera evaluation cycle precedes both ordinary world and panorama rendering.
    @Inject(method="updateCamera(Lnet/minecraft/client/DeltaTracker;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;ZZF)V"),
            require=1,allow=1)
    private void bridge$avatarFrameStart(DeltaTracker delta,CallbackInfo ci){
        dev.expertbridge.client.ClientAvatarRuntime.beginFrame();
    }

    @Inject(
            method = "renderLevel",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/renderer/GameRenderer;extractCamera(F)V",
                            shift = At.Shift.AFTER))
    private void bridge$visualFrame(DeltaTracker delta, CallbackInfo ci) {
        ClientVisuals.frame(delta.getGameTimeDeltaPartialTick(false));
        dev.expertbridge.client.ClientAnimations.labFrame();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
    private void bridge$worldStateLifetime(LevelRenderer renderer, GraphicsResourceAllocator resources,
                                                DeltaTracker delta, boolean outline, Camera camera,
                                                Matrix4f view, Matrix4f projection, Matrix4f cullingProjection,
                                                GpuBufferSlice fog, Vector4f fogColor, boolean renderSky,
                                                Operation<Void> original) {
        ClientBlockModels.beforeRender(camera.position());
        WorldRenderStates.beginWorldRender();
        try {
            original.call(renderer, resources, delta, outline, camera, view, projection, cullingProjection, fog, fogColor, renderSky);
        } finally {
            WorldRenderStates.endWorldRender();
        }
    }
}
