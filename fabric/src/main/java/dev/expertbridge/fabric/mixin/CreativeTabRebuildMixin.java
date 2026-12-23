package dev.expertbridge.fabric.mixin;

import dev.expertbridge.fabric.FabricCreativeCatalog;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CreativeModeTab.ItemDisplayParameters.class)
abstract class CreativeTabRebuildMixin {
    @Inject(method = "needsUpdate", at = @At("HEAD"), cancellable = true)
    private void expertbridge$rebuildChangedCatalog(CallbackInfoReturnable<Boolean> result) {
        // Fabric's pagination buttons read the existing parameters during render.
        // Rebuild on the native path without leaving the shared cache empty between frames.
        if (FabricCreativeCatalog.consumeTabChange()) result.setReturnValue(true);
    }
}
