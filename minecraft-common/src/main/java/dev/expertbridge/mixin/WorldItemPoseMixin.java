package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.WorldRenderStates;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SubmitNodeCollection.class)
abstract class WorldItemPoseMixin {
    @WrapOperation(method = "submitItem", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
    private PoseStack.Pose bridge$copyManagedItemPose(PoseStack.Pose pose, Operation<PoseStack.Pose> original) {
        var copy = WorldRenderStates.copyItemSubmissionPose(pose);
        return copy == null ? original.call(pose) : copy;
    }
}
