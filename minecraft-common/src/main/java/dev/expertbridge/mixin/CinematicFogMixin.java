package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientCinematics;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
abstract class CinematicFogMixin {
    @Inject(method = "computeFogColor", at = @At("RETURN"))
    private void expertbridge$cinematicHorizon(Camera camera, float partialTick, ClientLevel level,
                                               int distance, float darken, CallbackInfoReturnable<Vector4f> callback) {
        if (camera.getFluidInCamera() == FogType.NONE) ClientCinematics.tintAtmosphere(callback.getReturnValue());
    }
}
