package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.DeathCamera;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Screen.class)
abstract class DeathScreenInputHook {
 @Inject(method="keyPressed",at=@At("HEAD"),cancellable=true)
 private void cosmetics$skip(KeyEvent event,CallbackInfoReturnable<Boolean> cir){if((Object)this instanceof DeathScreen&&DeathCamera.active()){if(event.isEscape())DeathCamera.skip();cir.setReturnValue(true);}}
}