package dev.expertbridge.mixin;

import dev.expertbridge.client.ReplacedMobEquipmentState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemStackRenderState.class)
abstract class MobEquipmentRenderStateMixin implements ReplacedMobEquipmentState {
    @Unique private boolean bridge$hiddenEquipment;

    @Override
    public void bridge$markHiddenEquipment() {
        bridge$hiddenEquipment = true;
    }

    @Override
    public boolean bridge$isHiddenEquipment() {
        return bridge$hiddenEquipment;
    }
}
