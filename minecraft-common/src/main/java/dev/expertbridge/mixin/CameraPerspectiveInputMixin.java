package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientCameras;
import net.minecraft.client.Options;
import net.minecraft.client.CameraType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Discard old-scope queued motion at the actual F5 transition, never the next valid mouse event. */
@Mixin(Options.class)
public class CameraPerspectiveInputMixin {
 @Inject(method="setCameraType",at=@At("HEAD"))
 private void bridge$perspective(CameraType value,CallbackInfo ci){if(((Options)(Object)this).getCameraType()!=value)ClientCameras.perspectiveChanged(value.isFirstPerson());}
}
