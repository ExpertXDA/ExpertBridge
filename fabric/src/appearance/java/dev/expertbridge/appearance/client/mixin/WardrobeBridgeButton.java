package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.WardrobeHost;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="dev.expertbridge.client.BridgeButton")
abstract class WardrobeBridgeButton {
 @Inject(method="renderContents",at=@At("HEAD"),cancellable=true)
 private void cosmetics$draw(GuiGraphics g,int mx,int my,float dt,CallbackInfo ci){
  if(Minecraft.getInstance().screen instanceof WardrobeHost host&&host.cosmetics$paint((AbstractWidget)(Object)this,g,mx,my))ci.cancel();
 }
}
