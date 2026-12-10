package dev.expertbridge.neoforge;

import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.client.ClientUpdateNotice;
import dev.expertbridge.minecraft.BridgePayload;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = "expertbridge", dist = Dist.CLIENT)
public final class NeoClient {
    public NeoClient(IEventBus bus) {
        ClientUpdateNotice.start("neoforge", () -> net.neoforged.fml.ModList.get()
                .getModFileById("expertbridge").getFile().getFilePath());
        dev.expertbridge.client.ClientAvatarRenderEvents.install(new NeoAvatarRenderEvents());
        ClientBridge.animationCompatibility(net.neoforged.fml.ModList.get()::isLoaded);
        bus.addListener(
                (RegisterClientPayloadHandlersEvent e) ->
                        e.register(BridgePayload.TYPE, (p, c) -> ClientBridge.receive(p.bytes())));
        ClientBridge.sender(
                bytes -> ClientPacketDistributor.sendToServer(new BridgePayload(bytes)));
        NeoForge.EVENT_BUS.addListener(
                (ClientPlayerNetworkEvent.LoggingIn e) -> ClientBridge.join());
        NeoForge.EVENT_BUS.addListener(
                (ClientPlayerNetworkEvent.LoggingOut e) -> ClientBridge.departure());
    }
}
