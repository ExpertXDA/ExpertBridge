package dev.expertbridge.appearance.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.appearance.client.AccessoryWorld;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.state.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WingsLayer.class)
abstract class AccessoryLayer {
 @Inject(method="submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",at=@At("HEAD"),cancellable=true)
 private void cosmetics$wear(PoseStack p,SubmitNodeCollector out,int light,HumanoidRenderState state,float yaw,float pitch,CallbackInfo ci){
  if(state instanceof AvatarRenderState avatar&&((WingsLayer<?,?>)(Object)this).getParentModel() instanceof PlayerModel model&&(AccessoryWorld.draw(avatar,model,p,out)||dev.expertbridge.appearance.client.SkinWorld.wings(avatar,model,p,out,light)))ci.cancel();
 }
}
