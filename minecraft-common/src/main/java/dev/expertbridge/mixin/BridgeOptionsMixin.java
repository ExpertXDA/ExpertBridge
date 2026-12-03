package dev.expertbridge.mixin;

import dev.expertbridge.client.BridgeKeyControls;
import java.util.Arrays;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
abstract class BridgeOptionsMixin {
    @Shadow @Final @Mutable public KeyMapping[] keyMappings;

    @Inject(method = "load", at = @At("HEAD"))
    private void bridge$registerOpenControls(CallbackInfo ci) {
        var shortcut = BridgeKeyControls.openMapping();
        for (var mapping : keyMappings) {
            if (mapping == shortcut) return;
        }
        keyMappings = Arrays.copyOf(keyMappings, keyMappings.length + 2);
        keyMappings[keyMappings.length - 2] = shortcut;
        keyMappings[keyMappings.length - 1] = BridgeKeyControls.talkMapping();
    }
}
