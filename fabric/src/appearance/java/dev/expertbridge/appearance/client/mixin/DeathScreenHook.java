package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.DeathCamera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
@Mixin(DeathScreen.class)
abstract class DeathScreenHook extends Screen {
 protected DeathScreenHook(Component title){super(title);}
 @Inject(method="render",at=@At("HEAD"),cancellable=true)
 private void cosmetics$presentation(GuiGraphics graphics,int x,int y,float tick,CallbackInfo ci){
  if(!DeathCamera.active())return;graphics.drawCenteredString(Minecraft.getInstance().font,"Анимация смерти · Esc — пропустить",width/2,12,0xffd5ecff);ci.cancel();
 }
 @Inject(method="renderBackground",at=@At("HEAD"),cancellable=true)
 private void cosmetics$background(GuiGraphics graphics,int x,int y,float tick,CallbackInfo ci){if(DeathCamera.active())ci.cancel();}
 @Inject(method="mouseClicked",at=@At("HEAD"),cancellable=true)
 private void cosmetics$blockHiddenButtons(MouseButtonEvent event,boolean doubled,CallbackInfoReturnable<Boolean> cir){if(DeathCamera.active())cir.setReturnValue(true);}
}