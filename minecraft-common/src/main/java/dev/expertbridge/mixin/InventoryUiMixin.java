package dev.expertbridge.mixin;

import dev.expertbridge.client.InventoryUiOverlay;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(AbstractContainerScreen.class)
public abstract class InventoryUiMixin {
    @Inject(method = "removed", at = @At("HEAD"))
    private void bridge$removed(CallbackInfo ci) {
        if ((Object) this instanceof InventoryScreen) InventoryUiOverlay.clear(true);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void bridge$click(
            MouseButtonEvent event, boolean twice, CallbackInfoReturnable<Boolean> ci) {
        if (InventoryUiOverlay.click(event.x(), event.y(), event.button())) ci.setReturnValue(true);
    }
}
