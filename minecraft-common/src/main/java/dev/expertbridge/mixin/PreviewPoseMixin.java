package dev.expertbridge.mixin;

import dev.expertbridge.client.PreviewAvatarState;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Final player pose, after vanilla and native-model animation mods (including PAL). */
@Mixin(value = PlayerModel.class, priority = 500)
public abstract class PreviewPoseMixin {
    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V",
            at = @At("RETURN"),
            order = 2000)
    private void bridge$previewPose(AvatarRenderState state, CallbackInfo info) {
        var profile=dev.expertbridge.client.ClientAvatars.profile(state);
        if(profile!=null&&profile.mode()==dev.expertbridge.api.Avatars.Mode.NATIVE_APPEARANCE&&profile.humanoid().enabled(dev.expertbridge.api.Avatars.Parameter.HAIR_ENABLED)&&state.showHat&&!state.isInvisible&&!state.isSpectator)((PlayerModel)(Object)this).hat.visible=false;
        if(dev.expertbridge.client.ClientNativeAppearance.isPreview(state))return;
        if(dev.expertbridge.client.ClientAvatarOrdinaryPose.capturing()||dev.expertbridge.client.ClientAvatarRuntime.frame(state)!=null)return;
        dev.expertbridge.client.VisualHeldPose.pose(state, (HumanoidModel<?>) (Object) this);
        if (!(state instanceof PreviewAvatarState preview) || preview.reaction == null) {
            dev.expertbridge.client.AnimationModelPose.humanoid(
                    (HumanoidModel<?>) (Object) this, state);
            return;
        }
        var model = (HumanoidModel<?>) (Object) this;
        var frame = preview.reaction;
        float g = (float) frame.gesture(), orbit = (float) Math.sin(frame.phase() * 4) * g;
        switch (frame.state()) {
            case POINT -> {
                model.rightArm.xRot -= 1.25f * g;
                model.rightArm.yRot -= .25f * g;
                model.rightArm.zRot -= .12f * g;
            }
            case CAST_PREVIEW -> {
                model.rightArm.xRot -= 1.1f * g;
                model.leftArm.xRot -= .85f * g;
                model.rightArm.yRot -= .22f * g;
                model.leftArm.yRot += .22f * g;
                model.rightArm.zRot += .17f * orbit;
                model.leftArm.zRot -= .17f * orbit;
            }
            case ACCEPT -> {
                model.rightArm.xRot -= 1.05f * g;
                model.rightArm.yRot -= .4f * g;
                model.leftArm.xRot -= .5f * g;
            }
            case REJECT -> {
                model.head.xRot += .16f * g;
                model.head.zRot += (float) Math.sin(frame.phase() * 8) * .10f * g;
            }
            case INSPECT -> {
                model.head.xRot += .12f * g;
                model.rightArm.xRot -= .35f * g;
            }
            case RITUAL -> {
                model.rightArm.xRot -= 1.65f * g;
                model.leftArm.xRot -= 1.65f * g;
                model.rightArm.zRot += .5f * g;
                model.leftArm.zRot -= .5f * g;
            }
            default -> {}
        }
        if (preview.handsForward) {
            model.rightArm.xRot = -1.45f;
            model.leftArm.xRot = -1.45f;
            model.rightArm.yRot = -.38f;
            model.leftArm.yRot = .38f;
            model.rightArm.zRot = .04f;
            model.leftArm.zRot = -.04f;
        }
        if (preview.conjuring && preview.handsForward) {
            float pulse = (float) Math.sin(frame.phase() * 1.8) * .045f;
            model.rightArm.xRot += pulse;
            model.leftArm.xRot -= pulse;
            model.rightArm.zRot += pulse * .8f;
            model.leftArm.zRot += pulse * .8f;
        }
        if (preview.aim != null && preview.aim.weight() > .001) {
            var arm =
                    preview.aimArm == net.minecraft.world.entity.HumanoidArm.RIGHT
                            ? model.rightArm
                            : model.leftArm;
            float weight = (float) preview.aim.weight();
            arm.xRot += (preview.aim.pitch() - arm.xRot) * weight;
            arm.yRot += (preview.aim.yaw() - arm.yRot) * weight;
            arm.zRot *= 1 - weight;
        }
        dev.expertbridge.client.AnimationModelPose.humanoid(model, state);
        preview.posedRightArmY = model.rightArm.yRot;
        preview.posedLeftArmY = model.leftArm.yRot;
        preview.poseCalls++;
        preview.posedRightArmX = model.rightArm.xRot;
        preview.posedLeftArmX = model.leftArm.xRot;
        preview.posedHeadZ = model.head.zRot;
    }
}
