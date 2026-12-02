package dev.expertbridge.mixin;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.ClientAvatarHands;
import dev.expertbridge.client.ClientAvatarArmStyle;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ItemInHandRenderer.class)
abstract class AvatarHandSubmissionMixin {
 @Redirect(method={"renderPlayerArm","renderMapHand"},at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;getPlayerRenderer(Lnet/minecraft/client/player/AbstractClientPlayer;)Lnet/minecraft/client/renderer/entity/player/AvatarRenderer;"),require=2)
 private net.minecraft.client.renderer.entity.player.AvatarRenderer<AbstractClientPlayer> bridge$effectiveNativeHand(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher,AbstractClientPlayer player){return ClientAvatarArmStyle.handRenderer(dispatcher,player);}
 @Inject(method="renderArmWithItem",at=@At("HEAD"),cancellable=true,order=900)
 private void bridge$avatarHand(AbstractClientPlayer player,float partial,float pitch,InteractionHand hand,float swing,ItemStack stack,float equip,PoseStack poses,SubmitNodeCollector collector,int light,CallbackInfo ci){if(ClientAvatarHands.submit(player,partial,hand,poses,collector))ci.cancel();}
}
