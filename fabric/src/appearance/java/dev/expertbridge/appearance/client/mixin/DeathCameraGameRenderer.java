package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.DeathCamera;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
@Mixin(value=GameRenderer.class,priority=1100)
abstract class DeathCameraGameRenderer {
 @Inject(method={"bobHurt","bobView"},at=@At("HEAD"),cancellable=true)
 private void cosmetics$steady(PoseStack pose,float tick,CallbackInfo ci){if((DeathCamera.active()||dev.expertbridge.appearance.client.ArrivalCamera.active()))ci.cancel();}
 @Inject(method="getFov",at=@At("RETURN"),cancellable=true)
 private void cosmetics$fov(Camera camera,float f,boolean world,CallbackInfoReturnable<Float> cir){if((DeathCamera.active()||dev.expertbridge.appearance.client.ArrivalCamera.active()))cir.setReturnValue(70f);}
 @ModifyExpressionValue(method="renderItemInHand",at=@At(value="INVOKE",target="Lnet/minecraft/client/Options;getCameraType()Lnet/minecraft/client/CameraType;"))
 private CameraType cosmetics$hideHand(CameraType original){return (DeathCamera.active()||dev.expertbridge.appearance.client.ArrivalCamera.active())?CameraType.THIRD_PERSON_BACK:original;}
}