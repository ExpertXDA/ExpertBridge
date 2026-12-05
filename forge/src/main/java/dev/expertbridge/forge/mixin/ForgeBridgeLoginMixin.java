package dev.expertbridge.forge.mixin;

import dev.expertbridge.client.ClientBridge;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ForgeBridgeLoginMixin {
    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void expertbridge$initializePlaySession(ClientboundLoginPacket packet, CallbackInfo callback) {
        ClientBridge.join();
    }
}
