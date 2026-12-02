package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientCameras;import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Mixin;import org.spongepowered.asm.mixin.injection.At;import org.spongepowered.asm.mixin.injection.ModifyArg;
/** Nameplates only. Do not replace the CameraRenderState orientation shared by other renderers. */
@Mixin(targets="net.minecraft.client.renderer.feature.NameTagFeatureRenderer$Storage")
abstract class NameplateAlignmentMixin {
 @ModifyArg(method="add(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/CameraRenderState;)V",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"),index=0,require=1,allow=1)
 private Quaternionfc bridge$nameplateFacing(Quaternionfc original){return ClientCameras.nameplateFacing(original);}
}
