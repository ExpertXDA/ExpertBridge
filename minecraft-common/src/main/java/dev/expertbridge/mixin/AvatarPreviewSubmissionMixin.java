package dev.expertbridge.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.AvatarPreviewRenderState;
import dev.expertbridge.client.ClientAvatarSubmission;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Only private GUI marker states bypass ordinary dispatch; world actors remain untouched. */
@Mixin(EntityRenderDispatcher.class)
abstract class AvatarPreviewSubmissionMixin {
    @Inject(method="submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",at=@At("HEAD"),cancellable=true)
    private void bridge$preview(EntityRenderState state,CameraRenderState camera,double x,double y,double z,
            PoseStack poses,SubmitNodeCollector collector,CallbackInfo ci){
        if(state instanceof AvatarPreviewRenderState preview){
            ClientAvatarSubmission.submit(preview.frame,poses,collector);dev.expertbridge.client.ClientAvatarPreview.submitArmor(preview.armor,preview.frame,poses,collector);ci.cancel();
        }
    }
}
