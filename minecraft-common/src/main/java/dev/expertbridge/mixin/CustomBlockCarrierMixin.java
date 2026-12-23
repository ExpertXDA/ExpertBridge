package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientBlockModels;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class CustomBlockCarrierMixin {
    @Inject(method = "setBlocksDirty", at = @At("RETURN"))
    private void bridge$queueCarrierChange(BlockPos position, BlockState previous, BlockState current, CallbackInfo info) {
        ClientBlockModels.carrierChanged((ClientLevel) (Object) this, position);
    }
}
