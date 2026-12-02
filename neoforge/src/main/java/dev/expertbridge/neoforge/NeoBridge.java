package dev.expertbridge.neoforge;

import dev.expertbridge.minecraft.*;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod("expertbridge")
public final class NeoBridge {
    public NeoBridge(IEventBus bus) {
        bus.addListener(this::packets);
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.RegisterCommandsEvent e) ->
                        NativeServer.registerCommands(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> NativeServer.start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> NativeServer.stop());
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> NativeServer.tick());
        NeoForge.EVENT_BUS.addListener(
                (PlayerEvent.PlayerLoggedInEvent e) -> {
                    if (e.getEntity() instanceof ServerPlayer p) NativeServer.join(p);
                });
        NeoForge.EVENT_BUS.addListener(
                (PlayerEvent.PlayerLoggedOutEvent e) -> {
                    if (e.getEntity() instanceof ServerPlayer p) NativeServer.quit(p);
                });
    }

    private void packets(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .optional()
                .playBidirectional(
                        InternalPayload.TYPE,
                        InternalPayload.CODEC,
                        (p, c) ->
                                NativeServer.receiveInternal((ServerPlayer) c.player(), p.bytes()),
                        (p, c) ->
                                com.mojang.logging.LogUtils.getLogger()
                                        .warn(
                                                "Ignored server-only ExpertBridge payload on"
                                                        + " client"));
        e.registrar("1")
                .optional()
                .playBidirectional(
                        BridgePayload.TYPE,
                        BridgePayload.CODEC,
                        (p, c) -> NativeServer.receive((ServerPlayer) c.player(), p.bytes()));
    }
}
