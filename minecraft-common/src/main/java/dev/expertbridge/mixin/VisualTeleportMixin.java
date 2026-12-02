package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientVisuals;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.*;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class VisualTeleportMixin {
    @Inject(method = "handleTeleportEntity", at = @At("TAIL"))
    private void bridge$entityTeleport(ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        ClientVisuals.teleportEntity(packet.id());
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void bridge$playerTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player != null) ClientVisuals.teleportEntity(player.getId());
    }
}
