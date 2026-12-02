package dev.expertbridge.minecraft;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;

import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * Shared dedicated/integrated server adapter; all entry points require the Minecraft server thread.
 */
public final class NativeServer {

    private static java.util.function.BiConsumer<ServerPlayer, byte[]> mainTransport =
            (p, b) -> p.connection.send(new ClientboundCustomPayloadPacket(new BridgePayload(b)));
    private static java.util.function.BiConsumer<ServerPlayer, byte[]> internalTransport =
            (p, b) -> p.connection.send(new ClientboundCustomPayloadPacket(new InternalPayload(b)));

    public static void transport(
            java.util.function.BiConsumer<ServerPlayer, byte[]> main,
            java.util.function.BiConsumer<ServerPlayer, byte[]> internal) {
        mainTransport = main;
        internalTransport = internal;
    }

    private static BridgeServer bridge;
    private static RemoteApi remote;
    private static MinecraftServer server;
    private static Properties config;

    public static void start(MinecraftServer mc) {
        server = mc;
        config = new Properties();
        NativeServerConfig.load(config, mc.getServerDirectory().resolve("config/expertbridge-server.properties"));
        if (Boolean.parseBoolean(config.getProperty("proxy.enabled"))) {
            remote =
                    new RemoteApi(
                            config.getProperty("identity.server-id"),
                            config.getProperty("proxy.shared-secret"),
                            (id, bytes) -> {
                                var p = mc.getPlayerList().getPlayer(id);
                                if (p != null) internalTransport.accept(p, bytes);
                            },
                            e ->
                                    com.mojang.logging.LogUtils.getLogger()
                                            .error("ExpertBridge API listener failed", e));
            BridgeServices.install(remote);
            return;
        }

        bridge =
                new BridgeServer(
                        config.getProperty("identity.network-id"),
                        config.getProperty("identity.server-id"),
                        config.getProperty("client.minimum-version"),
                        Integer.parseInt(config.getProperty("limits.max-actions-per-player")),
                        Integer.parseInt(config.getProperty("limits.max-input-events-per-second")),
                        Long.parseLong(config.getProperty("protocol.handshake-timeout-ms")),
                        new BridgeServer.Transport() {
                            public void send(UUID p, byte[] bytes) {
                                var player = mc.getPlayerList().getPlayer(p);
                                if (player != null) mainTransport.accept(player, bytes);
                            }

                            public void warn(UUID p, ClientState state) {
                                var player = mc.getPlayerList().getPlayer(p);
                                if (player != null) download(player, state);
                            }
                        },
                        () -> System.nanoTime() / 1_000_000,
                        e ->
                                com.mojang.logging.LogUtils.getLogger()
                                        .error("ExpertBridge listener failed", e));
        bridge.warningOnce(
                Boolean.parseBoolean(
                        config.getProperty("client.warning-once-per-network-session", "true")));
        bridge.manifestBudget(
                Integer.parseInt(config.getProperty("limits.max-manifest-bytes", "65536")));
        BridgeServices.install(bridge);
    }

    public static void join(ServerPlayer player) {
        if (remote != null) remote.join(player.getUUID());
        else if (bridge != null) bridge.connect(player.getUUID());
    }

    public static void quit(ServerPlayer player) {
        if (remote != null) remote.quit(player.getUUID());
        else if (bridge != null) bridge.disconnect(player.getUUID());
    }

    public static void receive(ServerPlayer player, byte[] bytes) {
        if (bridge != null) bridge.receive(player.getUUID(), bytes);
    }

    public static void tick() {
        if (remote != null) remote.tick();
        else if (bridge != null) bridge.tick();
    }

    public static void receiveInternal(ServerPlayer player, byte[] bytes) {
        if (remote != null) remote.receive(player.getUUID(), bytes);
    }

    public static void stop() {
        if (remote != null) {
            for (var p : server.getPlayerList().getPlayers()) remote.quit(p.getUUID());
            BridgeServices.remove(remote);
            remote = null;
        }
        if (bridge != null) {
            for (var p : server.getPlayerList().getPlayers()) bridge.disconnect(p.getUUID());
            BridgeServices.remove(bridge);
            bridge = null;
        }
        server = null;
    }

    public static ClientState state(ServerPlayer p) {
        return remote != null
                ? remote.state(p.getUUID())
                : bridge == null ? ClientState.UNKNOWN : bridge.state(p.getUUID());
    }

    public static void registerCommands(
            com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>
                    dispatcher) {
        dispatcher.register(
                net.minecraft.commands.Commands.literal("expertbridge")
                        .then(
                                net.minecraft.commands.Commands.literal("status")
                                        .executes(
                                                c -> {
                                                    var p = c.getSource().getPlayerOrException();
                                                    p.sendSystemMessage(
                                                            Component.literal(
                                                                    "ExpertBridge: " + state(p)));
                                                    return 1;
                                                }))
                        .then(
                                net.minecraft.commands.Commands.literal("download")
                                        .executes(
                                                c -> {
                                                    download(c.getSource().getPlayerOrException());
                                                    return 1;
                                                })));
    }

    public static void download(ServerPlayer p) {
        download(p, state(p));
    }

    public static void download(ServerPlayer p, ClientState state) {
        boolean ru = p.clientInformation().language().startsWith("ru");
        String required = config.getProperty("client.minimum-version");
        boolean incompatible = state == ClientState.OUTDATED || state == ClientState.INCOMPATIBLE;
        p.sendSystemMessage(
                Component.literal(
                        incompatible
                                ? (ru
                                                ? "Твоя версия ExpertBridge несовместима; нужна "
                                                : "Your ExpertBridge version is incompatible;"
                                                        + " required: ")
                                        + required
                                : (ru
                                                ? "Для дополнительных возможностей сервера нужен"
                                                        + " ExpertBridge "
                                                : "Additional server features require ExpertBridge"
                                                        + " ")
                                        + required));
        for (String loader : NativeServerConfig.LOADERS) {
            String link = config.getProperty("client.download-links." + loader, "");
            if (link.isBlank()) continue;
            try {
                var uri = java.net.URI.create(link);
                if (!"https".equalsIgnoreCase(uri.getScheme())
                        || uri.getHost() == null
                        || uri.getUserInfo() != null) continue;
                p.sendSystemMessage(
                        Component.literal(loader)
                                .withStyle(
                                        style ->
                                                style.withColor(0x77d8ff)
                                                        .withUnderlined(true)
                                                        .withClickEvent(
                                                                new ClickEvent.OpenUrl(uri))));
            } catch (IllegalArgumentException ignored) {
            }
        }
        p.sendSystemMessage(
                Component.literal(
                        ru
                                ? "После установки перезапусти Minecraft. Без мода может быть"
                                        + " доступно запасное управление."
                                : "Restart Minecraft after installation. Fallback controls may be"
                                        + " available without the mod."));
    }
}
