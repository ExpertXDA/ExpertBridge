package dev.expertbridge.forge.mixin;

import dev.expertbridge.client.AppliedCameraAccess;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge copies CameraRenderState before its camera event, but consumes the view matrix afterward. */
@Mixin(GameRenderer.class)
abstract class ForgeCameraSnapshotMixin {
    @Inject(method="renderLevel",at=@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setRotation(FFF)V",shift=At.Shift.AFTER,remap=false),require=1,allow=1)
    private void bridge$syncAuthoredCamera(DeltaTracker delta,CallbackInfo ci){
        var renderer=(GameRenderer)(Object)this;
        var camera=renderer.getMainCamera();
        if(camera instanceof AppliedCameraAccess access){
            var applied=access.bridge$appliedCameraOrientation();
            if(applied.admitted())access.bridge$finishCameraAngles(renderer.getLevelRenderState().cameraRenderState.orientation);
        }
    }
}
