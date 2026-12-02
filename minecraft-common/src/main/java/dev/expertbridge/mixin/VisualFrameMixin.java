package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientVisuals;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class VisualFrameMixin {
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
}
