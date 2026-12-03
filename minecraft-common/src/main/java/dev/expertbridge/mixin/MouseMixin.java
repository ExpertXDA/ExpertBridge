package dev.expertbridge.mixin;

import dev.expertbridge.client.BridgeKeyControls;
import dev.expertbridge.client.ClientBridge;

import net.minecraft.client.MouseHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseMixin implements dev.expertbridge.client.CameraPointerBuffer {
    @org.spongepowered.asm.mixin.Shadow private double accumulatedDX;
    @org.spongepowered.asm.mixin.Shadow private double accumulatedDY;
    @org.spongepowered.asm.mixin.Unique
    public void expertbridge$discardCameraPointer(){accumulatedDX=0;accumulatedDY=0;}
    @Inject(method="turnPlayer",at=@At("HEAD"),cancellable=true)
    private void bridge$pointer(double elapsed,CallbackInfo ci){
        if((dev.expertbridge.client.ClientCameras.thirdPersonOrbitActive()&&dev.expertbridge.client.ClientCameras.pointer(accumulatedDX,accumulatedDY))||dev.expertbridge.client.ClientAvatarContactInput.pointer(accumulatedDX,accumulatedDY)||dev.expertbridge.client.ClientCameras.pointer(accumulatedDX,accumulatedDY)){
            // Vanilla handleAccumulatedMovement also clears these after turnPlayer.
            // Clear here as well so cancellation can never leave a replay/restore delta.
            accumulatedDX=0;accumulatedDY=0;ci.cancel();
        }
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void bridge$mouse(
            long window,
            net.minecraft.client.input.MouseButtonInfo info,
            int action,
            CallbackInfo ci) {
        if (BridgeKeyControls.mouse(window, action, info) || dev.expertbridge.client.ClientAvatarFreeTouchInput.button(info,action)||dev.expertbridge.client.ClientAvatarContactInput.button(info.button(),action)||dev.expertbridge.client.ClientSceneButtons.button(info.button(),action)||ClientBridge.routeKey(-1 - info.button(), action)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void bridge$scroll(long window, double x, double y, CallbackInfo ci) {
        if (dev.expertbridge.client.ClientAvatarFreeTouchInput.scroll(y)||ClientBridge.scroll(y)) ci.cancel();
    }
}
