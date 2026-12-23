package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.expertbridge.client.ReplacedMobEquipmentState;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ArmedEntityRenderState.class)
abstract class MobHandEquipmentMixin {
    @WrapWithCondition(method = "extractArmedEntityRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 2, allow = 2)
    private static boolean bridge$buildHandEquipment(ItemModelResolver resolver, ItemStackRenderState state,
                                                     ItemStack stack, ItemDisplayContext context, LivingEntity entity) {
        return ReplacedMobEquipmentState.buildEquipment(state);
    }
}
