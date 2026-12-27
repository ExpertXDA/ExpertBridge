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

@Mixin(value=ItemInHandRenderer.class,priority=950)
abstract class ItemInHandRendererSkin {
 @Inject(method="renderItem",at=@At("HEAD"),cancellable=true)
 private void cosmetics$skin(LivingEntity actor,ItemStack held,ItemDisplayContext ctx,PoseStack stack,SubmitNodeCollector out,int light,CallbackInfo ci){
  if(ctx.firstPerson()&&actor instanceof net.minecraft.world.entity.player.Player p&&SkinWorld.hand(p,held,ctx.leftHand(),true,stack,out,light))ci.cancel();
 }
}
