package dev.expertbridge.mixin;

import dev.expertbridge.client.InventoryUiOverlay;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InventoryScreen.class)
public abstract class InventoryUiRenderMixin {
    @Inject(method = "init", at = @At("TAIL"))
    private void bridge$opened(CallbackInfo ci) {
        dev.expertbridge.client.ClientBridge.inventoryOpened(this);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void bridge$render(GuiGraphics graphics, int mx, int my, float tick, CallbackInfo ci) {
        InventoryUiOverlay.render(graphics, mx, my);
    }
}
