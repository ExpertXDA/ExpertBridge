package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientAvatarFreeTouchInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Mirrors the source ScreenEvent.Opening hook without capturing chat/inventory screens. */
@Mixin(Minecraft.class)
public abstract class FreeTouchScreenMixin {
 @Inject(method="setScreen",at=@At("HEAD"))
 private void bridge$touchScreenOpening(Screen next,CallbackInfo ci){ClientAvatarFreeTouchInput.screenOpening(next);}
}
