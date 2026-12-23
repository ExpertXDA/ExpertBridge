package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.expertbridge.client.ClientBlockModels;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
abstract class SodiumCustomBlockTerrainMixin {
    @ModifyReturnValue(method = {"getBlockState(III)Lnet/minecraft/class_2680;",
            "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;"},
            at = @At("RETURN"), remap = false, require = 0)
    private BlockState bridge$replaceCarrier(BlockState carrier, int x, int y, int z) {
        return ClientBlockModels.terrainState(x, y, z, carrier);
    }
}
