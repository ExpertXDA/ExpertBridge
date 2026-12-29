package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.expertbridge.client.ClientMobTypes;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderDispatcher.class)
abstract class CustomMobRendererMixin {
    @ModifyExpressionValue(
            method = "getRenderer(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getType()Lnet/minecraft/world/entity/EntityType;"))
    private EntityType<?> bridge$rendererType(EntityType<?> type) {
        return ClientMobTypes.carrier(type);
    }

    @ModifyExpressionValue(
            method = "getRenderer(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;entityType:Lnet/minecraft/world/entity/EntityType;"))
    private EntityType<?> bridge$stateRendererType(EntityType<?> type) {
        return ClientMobTypes.carrier(type);
    }
}
