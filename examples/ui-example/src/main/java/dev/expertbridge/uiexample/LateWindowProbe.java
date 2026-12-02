package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;

import org.bukkit.*;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Deliberately delayed raw snapshot for an owned laboratory connection. Never enabled on normal servers. */
final class LateWindowProbe implements AutoCloseable {
    private final JavaPlugin plugin;
    private final ExpertBridgeApi api;
    private final Uis.Owner owner;
    private final Subscription sessions;
    private final Map<UUID, Long> epochs = new HashMap<>();

    LateWindowProbe(JavaPlugin plugin, ExpertBridgeApi api) {
        if (!Boolean.getBoolean("expertbridge.lab"))
            throw new IllegalStateException("Laboratory only");
        this.plugin = plugin;
        this.api = api;
        owner = api.uis().register("lateproof");
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, Wire.CHANNEL);
        sessions =
                api.clients()
                        .onSession(
                                event -> {
                                    if (event.connected() && event.state() == ClientState.ACTIVE)
                                        epochs.put(event.player(), event.epoch());
                                    else epochs.remove(event.player());
                                });
        owner.onClose(
                event -> {
                    if (event.reason() != Uis.CloseReason.CLIENT) return;
                    Long epoch = epochs.get(event.player());
                    if (epoch == null) return;
                    Bukkit.getScheduler()
                            .runTaskLater(
                                    plugin,
                                    () -> {
                                        var player = Bukkit.getPlayer(event.player());
                                        if (player == null
                                                || !Objects.equals(
                                                        epochs.get(event.player()), epoch)
                                                || api.clients().state(event.player())
                                                        != ClientState.ACTIVE) return;
                                        byte[] bytes =
                                                UiWire.encode(
                                                        new UiWire.Snapshot(
                                                                event.session(),
                                                                epoch,
                                                                2,
                                                                document(
                                                                        "Late snapshot must stay closed")));
                                        player.sendPluginMessage(
                                                plugin,
                                                Wire.CHANNEL,
                                                Wire.encode(
                                                        new Wire.UiChunk(
                                                                epoch,
                                                                event.session(),
                                                                2,
                                                                0,
                                                                1,
                                                                bytes)));
                                        plugin.getLogger().info("LATE_UI_SNAPSHOT_SENT");
                                    },
                                    20);
                });
    }

    void open(UUID player) {
        if (!epochs.containsKey(player))
            throw new IllegalStateException("Laboratory epoch not observed");
        owner.open(player, document("Close with Escape"));
    }

    private UiDocument document(String text) {
        return new UiDocument(
                new ActionId("lateproof:window"),
                UiDocument.SCHEMA,
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .size(280, 80)
                        .add(
                                UiNodes.node("message", UiDocument.Kind.TEXT)
                                        .size(270, 40)
                                        .text(text)
                                        .build())
                        .build());
    }

    public void close() {
        sessions.close();
        owner.close();
        epochs.clear();
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, Wire.CHANNEL);
    }
}
