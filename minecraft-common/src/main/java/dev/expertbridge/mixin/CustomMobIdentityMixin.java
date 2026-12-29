package dev.expertbridge.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.expertbridge.client.ClientMobTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class CustomMobIdentityMixin {
    @ModifyReturnValue(method = "getType", at = @At("RETURN"))
    private EntityType<?> bridge$identity(EntityType<?> carrier) {
        return ClientMobTypes.type((Entity) (Object) this, carrier);
    }
}
