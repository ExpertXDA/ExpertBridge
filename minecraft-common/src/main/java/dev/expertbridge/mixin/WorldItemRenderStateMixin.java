package dev.expertbridge.mixin;

import dev.expertbridge.client.WorldItemRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemDisplayEntityRenderState.class)
abstract class WorldItemRenderStateMixin implements WorldItemRenderState {
    @Unique private boolean bridge$managedItem;

    @Override
    public void bridge$markManagedItem() {
        bridge$managedItem = true;
    }

    @Override
    public boolean bridge$managedItem() {
        return bridge$managedItem;
    }
}
