package dev.expertbridge.mixin;

import net.minecraft.world.entity.Display.ItemDisplay;
import net.minecraft.world.item.*;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ItemDisplay.class)
public interface ItemDisplayAccess {
    @Invoker("getItemStack")
    ItemStack bridge$item();

    @Invoker("setItemStack")
    void bridge$item(ItemStack item);

    @Invoker("setItemTransform")
    void bridge$context(ItemDisplayContext context);

    @Invoker("updateRenderSubState")
    void bridge$refreshItem(boolean interpolate, float progress);
}
