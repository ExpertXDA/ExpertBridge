package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientHud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class HudUiMixin {
    @Inject(method="render",at=@At("HEAD"),cancellable=true)
    private void bridge$sceneOverlay(GuiGraphics g,DeltaTracker t,CallbackInfo ci){if(net.minecraft.client.Minecraft.getInstance().screen instanceof dev.expertbridge.client.RemoteUiScreen s&&s.suppressHud())ci.cancel();}
    @Inject(method = "render", at = @At("RETURN"))
    private void bridge$hud(GuiGraphics graphics, DeltaTracker tracker, CallbackInfo ci) {
        ClientHud.render(graphics);
        dev.expertbridge.client.ClientSceneMedia.render(graphics);
        dev.expertbridge.client.ClientCinematics.render(graphics);
        if (net.minecraft.client.Minecraft.getInstance().screen == null)
            dev.expertbridge.client.ClientInteractiveToasts.render(graphics, -1, -1, false);
    }
}
