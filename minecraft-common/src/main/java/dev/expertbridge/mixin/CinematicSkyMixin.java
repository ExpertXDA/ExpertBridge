package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientCinematics;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
abstract class CinematicSkyMixin {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void expertbridge$cinematicSky(ClientLevel level, float partialTick, Camera camera,
                                          SkyRenderState state, CallbackInfo callback) {
        state.skyColor = ClientCinematics.skyColor(state.skyColor);
        int horizon = state.sunriseAndSunsetColor;
        if ((horizon >>> 24) != 0)
            state.sunriseAndSunsetColor = (horizon & 0xff000000) | ClientCinematics.skyColor(horizon) & 0x00ffffff;
    }
}
