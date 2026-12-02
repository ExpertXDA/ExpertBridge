package dev.expertbridge.fabric;

import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.minecraft.BridgePayload;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.*;

public final class FabricClient implements ClientModInitializer {
    public void onInitializeClient() {
        ClientBridge.animationCompatibility(
                net.fabricmc.loader.api.FabricLoader.getInstance()::isModLoaded);
        ClientBridge.sender(bytes -> ClientPlayNetworking.send(new BridgePayload(bytes)));
        ClientPlayNetworking.registerGlobalReceiver(
                BridgePayload.TYPE,
                (payload, ctx) ->
                        ctx.client().execute(() -> ClientBridge.receive(payload.bytes())));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ClientBridge.join());
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> ClientBridge.departure());
    }
}
