package dev.expertbridge.examples;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.Vec;

import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public final class VisualExamplesPlugin extends JavaPlugin implements CommandExecutor, Listener {
    private Visuals visuals;
    private SpringExample springs;
    private MultimediaExample multimedia;
    private AuthoredMobExample authoredMobs;
    private final Map<UUID, Set<UUID>> instances = new HashMap<>();

    @Override
    public void onEnable() {
        var bridge = Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));
        visuals = bridge.visuals();
        MobAttachmentExample.register(visuals);
        WorldAnchorExample.register(visuals);
        authoredMobs = new AuthoredMobExample(this, visuals);
        Objects.requireNonNull(getCommand("bridgevisual")).setExecutor(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        if (bridge.hasPhysics()) springs = new SpringExample(this, bridge);
        if (bridge.hasMultimedia()) multimedia = new MultimediaExample(this, bridge);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("expertbridge.examples.visual")) return true;
        if (args.length < 2) return false;
        var viewer = Bukkit.getPlayerExact(args[1]);
        if (viewer == null) {
            sender.sendMessage("Player must be online");
            return true;
        }
        try {
            UUID id;
            if (args[0].equals("clear") && args.length == 2) {
                clear(viewer.getUniqueId());
                sender.sendMessage("Visual examples removed");
                return true;
            }
            if (!visuals.supported(viewer.getUniqueId()))
                throw new IllegalStateException("Client has not consented to visual protocol v1");
            if (args[0].equals("authored") && args.length == 3) {
                authoredMobs.bind(viewer, UUID.fromString(args[2]));
                sender.sendMessage("Authored mob bound");
                return true;
            }
            if (args[0].equals("authored-play") && args.length == 3) {
                authoredMobs.play(viewer.getUniqueId(), args[2]);
                sender.sendMessage("Playing authored clip " + args[2]);
                return true;
            }
            if (instances.getOrDefault(viewer.getUniqueId(), Set.of()).size() >= 16)
                throw new IllegalStateException("Clear previous examples first");
            String dimension = viewer.getWorld().getKey().toString();
            if (args[0].equals("mob") && args.length == 3) {
                var entity = Bukkit.getEntity(UUID.fromString(args[2]));
                if (!(entity instanceof LivingEntity)
                        || !entity.getWorld().equals(viewer.getWorld()))
                    throw new IllegalArgumentException(
                            "Living entity must exist in viewer's dimension");
                id =
                        MobAttachmentExample.show(
                                visuals, viewer.getUniqueId(), dimension, entity.getUniqueId());
            } else if (args[0].equals("world") && args.length == 5)
                id =
                        WorldAnchorExample.show(
                                visuals,
                                viewer.getUniqueId(),
                                dimension,
                                new Vec(
                                        Double.parseDouble(args[2]),
                                        Double.parseDouble(args[3]),
                                        Double.parseDouble(args[4])));
            else return false;
            instances.computeIfAbsent(viewer.getUniqueId(), key -> new HashSet<>()).add(id);
            sender.sendMessage("Visual example instance: " + id);
        } catch (IllegalArgumentException | IllegalStateException error) {
            sender.sendMessage(error.getMessage());
        }
        return true;
    }

    private void clear(UUID viewer) {
        if (authoredMobs != null) authoredMobs.clear(viewer);
        for (UUID id : instances.getOrDefault(viewer, Set.of())) visuals.remove(viewer, id);
        instances.remove(viewer);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    @Override
    public void onDisable() {
        if (authoredMobs != null) authoredMobs.close();
        if (springs != null) springs.close();
        if (multimedia != null) multimedia.close();
        if (visuals == null) return;
        for (UUID viewer : List.copyOf(instances.keySet())) clear(viewer);
        visuals.unregister(MobAttachmentExample.ASSET);
        visuals.unregister(WorldAnchorExample.ASSET);
    }
}
