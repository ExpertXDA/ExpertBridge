package dev.expertbridge.mixin;

import dev.expertbridge.client.BridgeKeyControls;
import dev.expertbridge.client.ClientBridge;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void bridge$key(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (BridgeKeyControls.keyboard(window, action, event)
                || ClientBridge.routeKey(event.key(), action, event.modifiers())) ci.cancel();
    }
}
