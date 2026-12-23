package dev.expertbridge.fabric.mixin;

import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(CreativeModeInventoryScreen.class)
public interface CreativeScreenAccess {
    @Invoker("slotClicked")
    void expertbridge$nativeCreativeClick(Slot slot, int slotId, int button, ClickType click);
}
