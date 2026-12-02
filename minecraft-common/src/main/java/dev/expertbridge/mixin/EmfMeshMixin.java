package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.expertbridge.client.BendingVertexConsumer;

import net.minecraft.client.model.geom.ModelPart;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "traben.entity_model_features.models.parts.EMFModelPart", remap = false)
abstract class EmfMeshMixin {
    @ModifyVariable(method = "renderLikeVanilla", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private VertexConsumer expertbridge$subtree(
            VertexConsumer vertices,
            PoseStack pose,
            VertexConsumer original,
            int light,
            int overlay,
            int color) {
        return BendingVertexConsumer.wrap((ModelPart) (Object) this, pose, vertices);
    }
}
