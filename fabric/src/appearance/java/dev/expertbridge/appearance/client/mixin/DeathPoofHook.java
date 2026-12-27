package dev.expertbridge.appearance.client.mixin;

import dev.expertbridge.appearance.client.Scenes;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class DeathPoofHook {
 @Inject(method="makePoofParticles",at=@At("HEAD"),cancellable=true)
 private void cosmetics$hideReplacedPoof(CallbackInfo ci){
  var actor=(LivingEntity)(Object)this;
  if(actor.level().isClientSide()&&Scenes.replacesDeath(actor))ci.cancel();
 }
}
