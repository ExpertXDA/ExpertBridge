package dev.expertbridge.client;

import net.minecraft.client.renderer.item.ItemStackRenderState;

public interface ReplacedMobEquipmentState {
    void bridge$markHiddenEquipment();

    boolean bridge$isHiddenEquipment();

    static boolean buildEquipment(ItemStackRenderState state) {
        if (!((ReplacedMobEquipmentState) state).bridge$isHiddenEquipment()) return true;
        state.clear();
        return false;
    }
}
