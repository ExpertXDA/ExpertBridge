package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientAvatarLayer;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(AvatarRenderer.class)
abstract class AvatarGeometryLayerMixin {
 @Inject(method="extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",at=@At("RETURN"))
 private void bridge$extractAvatar(net.minecraft.world.entity.Avatar actor,AvatarRenderState state,float partial,CallbackInfo ci){dev.expertbridge.client.ClientAvatarRuntime.extract(actor,state,partial);}

 @SuppressWarnings("unchecked")
 @Inject(method="<init>",at=@At("RETURN"))
 private void bridge$addAvatarLayer(net.minecraft.client.renderer.entity.EntityRendererProvider.Context context,boolean slim,CallbackInfo ci){
  dev.expertbridge.client.ClientAvatarHands.equipment(context.getEquipmentRenderer());
  ((LivingRendererAccess)(Object)this).bridge$addLayer(new ClientAvatarLayer((RenderLayerParent<AvatarRenderState,PlayerModel>)(Object)this,context.getEquipmentRenderer()));
  ((LivingRendererAccess)(Object)this).bridge$addLayer(new dev.expertbridge.client.ClientSkinOverlayLayer((RenderLayerParent<AvatarRenderState,PlayerModel>)(Object)this));
 }
}
