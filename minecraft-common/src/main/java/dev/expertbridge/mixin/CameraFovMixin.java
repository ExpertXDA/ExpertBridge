package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientCameras;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(GameRenderer.class)
public abstract class CameraFovMixin {
 @Inject(method="getFov",at=@At("RETURN"),cancellable=true)
 private void bridge$firstPersonFov(Camera camera,float partial,boolean useSetting,CallbackInfoReturnable<Float> cir){
  cir.setReturnValue(ClientCameras.fov(cir.getReturnValue(),partial));
 }
}
