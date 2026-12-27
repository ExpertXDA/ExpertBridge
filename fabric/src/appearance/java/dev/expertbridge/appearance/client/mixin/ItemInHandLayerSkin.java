package dev.expertbridge.appearance.client.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.appearance.client.SkinWorld;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.layers.*;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerSkin {
 @Inject(method="submitArmWithItem",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"),cancellable=true)
 private void cosmetics$skin(ArmedEntityRenderState s,ItemStackRenderState item,ItemStack held,HumanoidArm arm,PoseStack stack,SubmitNodeCollector out,int light,CallbackInfo ci){
  if(s instanceof AvatarRenderState state&&SkinWorld.third(state,held,arm,stack,out,light)){
   stack.popPose();ci.cancel();
  }
 }
}
