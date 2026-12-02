package dev.expertbridge.example;

import dev.expertbridge.api.*;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Separate example only: no scarf gameplay, ownership inferred only by explicit admin grant. */
public final class ScarfExample extends JavaPlugin
        implements Listener, CommandExecutor, TabCompleter {
    private ExpertBridgeApi bridge;
    private AutoCloseable input;
    private final Set<UUID> owners = new HashSet<>();
    private final ActionId grab = new ActionId("example:scarf/grab");

    public void onEnable() {
        bridge = Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));
        bridge.input()
                .register(
                        new ActionDefinition(
                                        grab,
                                        "Scarf",
                                        "Grab",
                                        "Integration example: no gameplay effect",
                                        Set.of(EventType.values()),
                                        List.of(71),
                                        Scope.BACKEND)
                                .localized(
                                        "ru_ru",
                                        "Шарф",
                                        "Схватить",
                                        "Пример интеграции: игрового эффекта нет"));
        input =
                bridge.input()
                        .onInput(
                                e -> {
                                    if (e.action().equals(grab)) {
                                        getLogger()
                                                .info(
                                                        "BRIDGE_INPUT player="
                                                                + e.player()
                                                                + " type="
                                                                + e.type()
                                                                + " synthetic="
                                                                + e.synthetic());
                                        var p = Bukkit.getPlayer(e.player());
                                        if (p != null)
                                            p.sendMessage("ExpertBridge example: " + e.type());
                                    }
                                });
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("bridgeexample").setExecutor(this);
        getCommand("bridgeexample").setTabCompleter(this);
        for (String id : getConfig().getStringList("owners")) owners.add(UUID.fromString(id));
        for (var p : Bukkit.getOnlinePlayers())
            if (owners.contains(p.getUniqueId()))
                bridge.input().availability(p.getUniqueId(), grab, true);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        if (owners.contains(e.getPlayer().getUniqueId()))
            bridge.input().availability(e.getPlayer().getUniqueId(), grab, true);
    }

    public void onDisable() {
        try {
            if (input != null) input.close();
        } catch (Exception ex) {
            getLogger().warning(ex.toString());
        }
        if (bridge != null) bridge.input().unregister(grab);
    }

    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (a.length == 1 && a[0].equals("fallback") && s instanceof Player p) {
            if (owners.contains(p.getUniqueId())
                    && bridge.clients().fallbackRequired(p.getUniqueId()))
                p.sendMessage("ExpertBridge fallback example: GRAB");
            else p.sendMessage("Fallback unavailable");
            return true;
        }
        if (!s.hasPermission("expertbridge.example.admin")) {
            s.sendMessage("No permission");
            return true;
        }
        if (a.length != 2 || !Set.of("grant", "revoke").contains(a[0])) return false;
        Player p = Bukkit.getPlayerExact(a[1]);
        if (p == null) {
            s.sendMessage("Player must be online");
            return true;
        }
        boolean grant = a[0].equals("grant");
        if (grant) owners.add(p.getUniqueId());
        else owners.remove(p.getUniqueId());
        bridge.input().availability(p.getUniqueId(), grab, grant);
        getConfig().set("owners", owners.stream().map(UUID::toString).toList());
        saveConfig();
        s.sendMessage("ExpertBridge " + a[0] + " " + p.getName());
        getLogger().info("BRIDGE_AVAILABILITY " + a[0] + " " + p.getName());
        return true;
    }

    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length == 1)
            return List.of("grant", "revoke", "fallback").stream()
                    .filter(v -> v.startsWith(a[0]))
                    .toList();
        if (a.length == 2 && s.hasPermission("expertbridge.example.admin"))
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(v -> v.startsWith(a[1]))
                    .toList();
        return List.of();
    }
}
