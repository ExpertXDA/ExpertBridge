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

@Mixin(HumanoidArmorLayer.class)
abstract class HumanoidArmorLayerSkin {
 @Inject(method="renderArmorPiece",at=@At("HEAD"),cancellable=true)
 private void cosmetics$skin(PoseStack stack,SubmitNodeCollector out,ItemStack held,EquipmentSlot slot,int light,HumanoidRenderState s,CallbackInfo ci){
  if(s instanceof AvatarRenderState state&&((HumanoidArmorLayer<?,?,?>)(Object)this).getParentModel() instanceof PlayerModel model&&SkinWorld.armor(state,model,held,slot,stack,out,light))ci.cancel();
 }
}
