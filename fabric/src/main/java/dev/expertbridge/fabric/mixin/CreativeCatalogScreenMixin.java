package dev.expertbridge.fabric.mixin;

import dev.expertbridge.fabric.FabricCreativeCatalog;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeCatalogScreenMixin {
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void expertbridge$click(Slot slot, int slotId, int button, ClickType click, CallbackInfo callback) {
        if (slot != null && FabricCreativeCatalog.click((CreativeModeInventoryScreen) (Object) this,
                slot, slotId, button, click)) callback.cancel();
    }
}
