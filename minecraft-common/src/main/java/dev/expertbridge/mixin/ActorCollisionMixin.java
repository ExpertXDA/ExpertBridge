package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientActorCollisions;import net.minecraft.world.entity.Entity;import org.spongepowered.asm.mixin.Mixin;import org.spongepowered.asm.mixin.injection.*;import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Entity.class)
public abstract class ActorCollisionMixin {@Inject(method="push(Lnet/minecraft/world/entity/Entity;)V",at=@At("HEAD"),cancellable=true)private void bridge$filterPush(Entity other,CallbackInfo ci){if(ClientActorCollisions.suppress((Entity)(Object)this,other))ci.cancel();}}
