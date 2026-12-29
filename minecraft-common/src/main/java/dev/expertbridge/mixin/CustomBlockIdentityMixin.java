package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.expertbridge.client.ClientBlockModels;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
abstract class CustomBlockIdentityMixin {
    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState bridge$clientState(BlockState carrier, BlockPos position) {
        if ((Object) this instanceof ClientLevel level)
            return ClientBlockModels.nativeState(level, position, carrier);
        return carrier;
    }
}
