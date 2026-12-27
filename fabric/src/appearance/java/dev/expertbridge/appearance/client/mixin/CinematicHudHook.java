package dev.expertbridge.appearance.client.mixin;

import dev.expertbridge.appearance.client.ArrivalCamera;
import dev.expertbridge.appearance.client.DeathCamera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class CinematicHudHook {
 @Inject(method={"renderCrosshair","renderHotbarAndDecorations"},at=@At("HEAD"),cancellable=true)
 private void cosmetics$hideAim(GuiGraphics graphics,DeltaTracker tick,CallbackInfo ci){
  if(ArrivalCamera.active()||DeathCamera.active())ci.cancel();
 }
 @Inject(method="render",at=@At("TAIL"))
 private void cosmetics$skipHint(GuiGraphics graphics,DeltaTracker tick,CallbackInfo ci){
  if(ArrivalCamera.active()&&!Minecraft.getInstance().options.hideGui)
   graphics.drawCenteredString(Minecraft.getInstance().font,"Esc — пропустить",graphics.guiWidth()/2,graphics.guiHeight()-24,0xffd5ecff);
 }
}
