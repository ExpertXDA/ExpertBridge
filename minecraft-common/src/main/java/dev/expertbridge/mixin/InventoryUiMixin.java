package dev.expertbridge.mixin;

import dev.expertbridge.client.InventoryUiOverlay;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(AbstractContainerScreen.class)
public abstract class InventoryUiMixin {
    @Unique private int bridge$overlayButtons;

    @Inject(method = "removed", at = @At("HEAD"))
    private void bridge$removed(CallbackInfo ci) {
        bridge$overlayButtons = 0;
        if ((Object) this instanceof InventoryScreen) InventoryUiOverlay.clear(true);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void bridge$click(
            MouseButtonEvent event, boolean twice, CallbackInfoReturnable<Boolean> ci) {
        if (!InventoryUiOverlay.click(event.x(), event.y(), event.button())) return;
        bridge$overlayButtons |= 1 << event.button();
        ci.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void bridge$release(MouseButtonEvent event, CallbackInfoReturnable<Boolean> ci) {
        int button = 1 << event.button();
        if ((bridge$overlayButtons & button) == 0) return;
        // Vanilla interprets an unclaimed release outside the container as an item drop.
        bridge$overlayButtons &= ~button;
        ci.setReturnValue(true);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void bridge$drag(MouseButtonEvent event, double deltaX, double deltaY,
                             CallbackInfoReturnable<Boolean> ci) {
        if ((bridge$overlayButtons & (1 << event.button())) != 0) ci.setReturnValue(true);
    }
}
