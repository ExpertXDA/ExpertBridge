package example;

import dev.expertbridge.api.*;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class MyBridgePlugin extends JavaPlugin implements Listener {
    private ExpertBridgeApi bridge;
    private ActionHandle grab;

    @Override
    public void onEnable() {
        bridge =
                Objects.requireNonNull(
                        Bukkit.getServicesManager().load(ExpertBridgeApi.class),
                        "ExpertBridge service is unavailable");
        grab =
                bridge.input()
                        .action(
                                new ActionDefinition(
                                                new ActionId("myplugin:scarf/grab"),
                                                "Scarf",
                                                "Grab",
                                                "Activate grab",
                                                Set.of(EventType.PRESS),
                                                List.of(71),
                                                Scope.BACKEND)
                                        .localized(
                                                "ru_ru",
                                                "Шарф",
                                                "Схватить",
                                                "Активировать захват"));

        grab.onInput(
                event -> {
                    Player player = Bukkit.getPlayer(event.player());
                    if (player == null || !player.hasPermission("myplugin.grab")) return;
                    player.sendMessage("Grab received");
                });
        Bukkit.getPluginManager().registerEvents(this, this);
        for (Player player : Bukkit.getOnlinePlayers()) refresh(player);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    private void refresh(Player player) {
        if (player.hasPermission("myplugin.grab")) grab.grant(player.getUniqueId());
        else grab.revoke(player.getUniqueId());
    }

    @Override
    public void onDisable() {
        if (grab != null) grab.close();
    }
}
