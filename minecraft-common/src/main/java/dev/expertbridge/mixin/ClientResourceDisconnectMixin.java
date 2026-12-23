package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientResourcePacks;
import net.minecraft.client.resources.server.DownloadedPackSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DownloadedPackSource.class)
abstract class ClientResourceDisconnectMixin {
    @Inject(method = "cleanupAfterDisconnect", at = @At("HEAD"))
    private void bridge$unmountSessionPacks(CallbackInfo callback) {
        ClientResourcePacks.beforeNativeDisconnect();
    }
}
