package dev.expertbridge.fabric.mixin;

import dev.expertbridge.fabric.FabricCreativeCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CreativeModeTab.class)
abstract class CreativeTabMixin {
    @Inject(method = "getDisplayName", at = @At("HEAD"), cancellable = true)
    private void expertbridge$title(CallbackInfoReturnable<Component> result) {
        var title = FabricCreativeCatalog.title((CreativeModeTab) (Object) this);
        if (title != null) result.setReturnValue(title);
    }

    @Inject(method = "getIconItem", at = @At("HEAD"), cancellable = true)
    private void expertbridge$icon(CallbackInfoReturnable<ItemStack> result) {
        var icon = FabricCreativeCatalog.icon((CreativeModeTab) (Object) this);
        if (icon != null) result.setReturnValue(icon);
    }

    @Inject(method = "shouldDisplay", at = @At("HEAD"), cancellable = true)
    private void expertbridge$visibility(CallbackInfoReturnable<Boolean> result) {
        var tab = (CreativeModeTab) (Object) this;
        if (FabricCreativeCatalog.owns(tab)) result.setReturnValue(FabricCreativeCatalog.visible(tab));
    }
}
