package dev.expertbridge.statusexample;

import dev.expertbridge.api.*;
import dev.expertbridge.paper.PaperItems;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** A second independent consumer. Preview slots observe vanilla items and cannot move or own them. */
public final class StatusExample extends JavaPlugin implements Listener {
    private Uis service;
    private Uis.Owner owner;
    private final Map<UUID, Boolean> viewers = new HashMap<>();
    private final Set<UUID> previewUnavailable = new HashSet<>();
    private static final ActionId HUD = new ActionId("statusdemo:health"),
            PREVIEW = new ActionId("statusdemo:preview");

    @Override
    public void onEnable() {
        Objects.requireNonNull(getCommand("bridgestatus")).setExecutor(this);
        var api = Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));
        if (!api.hasUis()) {
            getLogger().warning("This adapter has no UI service; /bridgestatus uses text fallback");
            return;
        }
        service = api.uis();
        owner = service.register("statusdemo");
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler()
                .runTaskTimer(
                        this,
                        () -> {
                            for (var entry : List.copyOf(viewers.entrySet())) {
                                var player = Bukkit.getPlayer(entry.getKey());
                                if (player == null) continue;
                                if (!entry.getValue()
                                        && !player.hasPermission("expertbridge.status-example")) {
                                    remove(player.getUniqueId());
                                    continue;
                                }
                                publish(player);
                            }
                        },
                        20,
                        20);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        var player =
                args.length == 1
                        ? Bukkit.getPlayerExact(args[0])
                        : sender instanceof Player p ? p : null;
        if (player == null) {
            sender.sendMessage("Usage: bridgestatus <online player>");
            return true;
        }
        if (service == null || !service.supported(player.getUniqueId())) {
            sender.sendMessage("Health: " + player.getHealth() + "; server UI unavailable");
            return true;
        }
        if (viewers.containsKey(player.getUniqueId())) {
            remove(player.getUniqueId());
            return true;
        }
        viewers.put(player.getUniqueId(), sender != player);
        publish(player);
        return true;
    }

    private void publish(Player player) {
        if (!service.supported(player.getUniqueId())) return;
        boolean ru = player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
        var hud =
                UiNodes.node("hud", UiDocument.Kind.COLUMN)
                        .at(172, 8)
                        .size(150, 28)
                        .add(
                                UiNodes.node("health", UiDocument.Kind.TEXT)
                                        .size(150, 12)
                                        .text(
                                                (ru ? "Здоровье: " : "Health: ")
                                                        + Math.round(player.getHealth() * 10)
                                                                / 10.0)
                                        .build(),
                                UiNodes.node("bar", UiDocument.Kind.PROGRESS)
                                        .size(100, 5)
                                        .text(
                                                Double.toString(
                                                        Math.clamp(
                                                                player.getHealth()
                                                                        / Math.max(
                                                                                1,
                                                                                player
                                                                                        .getMaxHealth()),
                                                                0,
                                                                1)))
                                        .build())
                        .build();
        owner.hud(
                player.getUniqueId(),
                new UiDocument(HUD, UiDocument.SCHEMA, hud, UiDocument.Surface.HUD));
        var preview =
                UiNodes.node("preview", UiDocument.Kind.PANEL)
                        .size(44, 100)
                        .text(ru ? "Обзор" : "View");
        for (int slot = 0; slot < 8; slot++) {
            var item = player.getInventory().getItem(slot);
            String json;
            try {
                json = PaperItems.json(item);
                if (json.length() > 4096) {
                    unavailable(player, ru);
                    return;
                }
            } catch (RuntimeException unavailable) {
                unavailable(player, ru);
                return;
            }
            preview.add(
                    UiNodes.node("hotbar-" + slot, UiDocument.Kind.READ_ONLY_SLOT)
                            .size(18, 18)
                            .text(json)
                            .enabled(false)
                            .build());
        }
        try {
            owner.inventory(
                    player.getUniqueId(),
                    new UiDocument(
                            PREVIEW,
                            UiDocument.SCHEMA,
                            preview.build(),
                            UiDocument.Surface.PLAYER_INVENTORY));
            previewUnavailable.remove(player.getUniqueId());
        } catch (IllegalArgumentException unsupported) {
            unavailable(player, ru);
        }
    }

    private void unavailable(Player player, boolean ru) {
        owner.removeInventory(player.getUniqueId(), PREVIEW);
        if (previewUnavailable.add(player.getUniqueId()))
            player.sendMessage(
                    ru
                            ? "Предмет слишком сложный для панели обзора. Сам предмет остаётся в обычном инвентаре."
                            : "An item cannot be displayed in the preview. The actual item stays in your inventory.");
    }

    private void remove(UUID player) {
        viewers.remove(player);
        previewUnavailable.remove(player);
        owner.removeHud(player, HUD);
        owner.removeInventory(player, PREVIEW);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        viewers.remove(event.getPlayer().getUniqueId());
        previewUnavailable.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public void onDisable() {
        if (owner != null) owner.close();
        viewers.clear();
        previewUnavailable.clear();
    }
}
