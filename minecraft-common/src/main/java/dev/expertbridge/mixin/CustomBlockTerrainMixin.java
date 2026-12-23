package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.expertbridge.client.ClientBlockModels;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderSectionRegion.class)
abstract class CustomBlockTerrainMixin {
    /** The render region is a chunk-build snapshot, separate from the client collision world. */
    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState bridge$replaceCarrier(BlockState carrier, BlockPos position) {
        return ClientBlockModels.terrainState(position, carrier);
    }
}
