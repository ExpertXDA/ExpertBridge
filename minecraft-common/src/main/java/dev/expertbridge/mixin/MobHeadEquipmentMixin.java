package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.expertbridge.client.ReplacedMobEquipmentState;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
abstract class MobHeadEquipmentMixin {
    @WrapWithCondition(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
    private boolean bridge$buildHeadEquipment(ItemModelResolver resolver, ItemStackRenderState state,
                                             ItemStack stack, ItemDisplayContext context, LivingEntity entity) {
        return ReplacedMobEquipmentState.buildEquipment(state);
    }
}
