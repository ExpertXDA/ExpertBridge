package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.ArrivalCamera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ArrivalInputHook {
 @Inject(method="startUseItem",at=@At("HEAD"),cancellable=true)
 private void cosmetics$familiar(CallbackInfo ci){if(dev.expertbridge.appearance.client.FamiliarWorld.use())ci.cancel();}
 @Inject(method="pauseGame",at=@At("HEAD"),cancellable=true)
 private void cosmetics$skipArrival(boolean pauseOnly,CallbackInfo ci){
  if(ArrivalCamera.active()){
   ArrivalCamera.skip();
   ci.cancel();
  }
 }
}
