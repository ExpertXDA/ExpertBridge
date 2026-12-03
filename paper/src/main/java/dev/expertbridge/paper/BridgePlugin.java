package dev.expertbridge.paper;

import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.OwnerOnlyFile;
import dev.expertbridge.core.Wire;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class BridgePlugin extends JavaPlugin
        implements Listener, PluginMessageListener, CommandExecutor, TabCompleter {
    private static final String SECRET_PURPOSE = "backend relay configuration";

    private PaperBridgeRuntime runtime;
    private PaperClientMessages messages;
    private PaperBridgeCommands commands;
    private PaperBridgeUpdates updates;
    private Subscription startupPack;

    @Override
    public void onEnable() {
        prepareConfig();
        runtime = new PaperBridgeRuntime(this, (player, state) -> messages.download(player, state));
        var api = runtime.api();
        messages = new PaperClientMessages(this, api.clients());
        api.clients().onSession(messages::sessionChanged);
        updates = new PaperBridgeUpdates(this, messages);
        commands = new PaperBridgeCommands(this, api.clients(), messages, runtime.animations(), api.visuals(), updates);

        var messenger = getServer().getMessenger();
        messenger.registerIncomingPluginChannel(this, InternalWire.CHANNEL, this);
        messenger.registerOutgoingPluginChannel(this, InternalWire.CHANNEL);
        messenger.registerIncomingPluginChannel(this, Wire.CHANNEL, this);
        messenger.registerOutgoingPluginChannel(this, Wire.CHANNEL);

        getServer().getPluginManager().registerEvents(this, this);
        getServer()
                .getServicesManager()
                .register(ExpertBridgeApi.class, api, this, ServicePriority.Normal);
        startupPack = PaperStartupPack.register(this, runtime);
        var command = Objects.requireNonNull(getCommand("expertbridge"));
        command.setExecutor(this);
        command.setTabCompleter(this);
        getServer().getScheduler().runTaskTimer(this, runtime::tick, 1, 1);
        for (var player : Bukkit.getOnlinePlayers()) runtime.connect(player.getUniqueId());
        updates.start();
    }

    private void prepareConfig() {
        try {
            var directory =
                    OwnerOnlyFile.prepareDirectory(getDataFolder().toPath(), SECRET_PURPOSE);
            saveDefaultConfig();
            OwnerOnlyFile.secure(directory.resolve("config.yml"), SECRET_PURPOSE);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent e) {
        var player = e.getPlayer();
        var id = player.getUniqueId();
        if (runtime.isOwnerThread()) {
            runtime.connect(id);
            updates.join(player);
        }
        else getServer().getScheduler().runTask(this, () -> {
            if (Bukkit.getPlayer(id) == player) {
                runtime.connect(id);
                updates.join(player);
            }
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        var player = e.getPlayer();
        var id = player.getUniqueId();
        invalidateAnimation(player);
        if (runtime.isOwnerThread()) disconnect(id);
        else getServer().getScheduler().runTask(this, () -> {
            var current = Bukkit.getPlayer(id);
            if (current == null || current == player) disconnect(id);
        });
    }

    @EventHandler
    public void worldChanged(PlayerChangedWorldEvent e) {
        invalidateAnimation(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        if (translationChanged(e.getFrom(), e.getTo())) invalidateAnimation(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleportEntity(org.bukkit.event.entity.EntityTeleportEvent e) {
        if (translationChanged(e.getFrom(), e.getTo())) invalidateAnimation(e.getEntity());
    }

    private static boolean translationChanged(Location from, Location to) {
        return to != null
                && (from.getWorld() != to.getWorld()
                        || from.getX() != to.getX()
                        || from.getY() != to.getY()
                        || from.getZ() != to.getZ());
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent e) {
        invalidateAnimation(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(org.bukkit.event.entity.EntityDeathEvent e) {
        invalidateAnimation(e.getEntity());
    }

    @EventHandler
    public void consumerDisabled(org.bukkit.event.server.PluginDisableEvent e) {
        // Leaf emits PluginDisableEvent from ServerShutdownThread while the server thread is
        // already gone. Animation owners are deliberately server-thread confined, and there is
        // no safe scheduler path left at that point. The process is terminating anyway.
        if (e.getPlugin() == this || runtime == null || !runtime.isOwnerThread()) return;
        runtime.releaseMultimedia(e.getPlugin().getName());
        var animations = runtime.animations();
        if (animations != null) animations.release(e.getPlugin().getName());
    }

    private void invalidateAnimation(org.bukkit.entity.Entity entity) {
        var animations = runtime.animations();
        if (animations != null) animations.entityInvalidated(entity.getUniqueId());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        runtime.receive(channel, player.getUniqueId(), data);
    }

    @Override
    public void onDisable() {
        if (updates != null) updates.close();
        if (runtime != null) runtime.closeMultimedia();
        // Paper/Leaf invokes plugin shutdown from ServerShutdownThread. Do not call Bridge or
        // Animation APIs there: both own mutable state on the primary server thread, which has
        // already stopped. Regular plugin disables still run the complete cleanup below.
        if (runtime != null && !runtime.isOwnerThread()) {
            try {
                runtime.stopOutboundWorkers();
            } finally {
                getServer().getServicesManager().unregisterAll(this);
            }
            return;
        }
        var cleanup = new java.util.ArrayList<Runnable>();
        if (startupPack != null) cleanup.add(startupPack::close);
        if (runtime != null) {
            var animations = runtime.animations();
            if (animations != null) cleanup.add(animations::shutdown);
            for (var player : Bukkit.getOnlinePlayers()) {
                var id = player.getUniqueId();
                cleanup.add(() -> disconnect(id));
            }
            cleanup.add(runtime::closeOutboundPreparation);
        }
        cleanup.add(() -> getServer().getServicesManager().unregisterAll(this));
        RuntimeException failure = null;
        for (var action : cleanup) {
            try { action.run(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error && failure.getSuppressed().length < 16) failure.addSuppressed(error);
            }
        }
        if (failure != null) getLogger().log(java.util.logging.Level.SEVERE, "ExpertBridge shutdown cleanup failed", failure);
    }

    private void disconnect(UUID player) {
        RuntimeException failure = null;
        try { messages.disconnected(player); } catch (RuntimeException error) { failure = error; }
        try { runtime.disconnect(player); }
        catch (RuntimeException error) {
            if (failure == null) failure = error;
            else if (failure != error) failure.addSuppressed(error);
        }
        if (failure != null) throw failure;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!runtime.isOwnerThread()) {
            var arguments = args.clone();
            getServer().getScheduler().runTask(this, () -> {
                if (sender instanceof Player player && Bukkit.getPlayer(player.getUniqueId()) != player)
                    return;
                runCommand(sender, command, label, arguments);
            });
            return true;
        }
        return runCommand(sender, command, label, args);
    }

    private boolean runCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("voice-share")) {
            if (sender instanceof Player player) runtime.voiceSharing(player, args);
            else sender.sendMessage("Only players can grant microphone consent.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("multimedia") && sender.hasPermission("expertbridge.admin.status")) {
            sender.sendMessage(runtime.multimediaStatus());
            return true;
        }
        return commands.onCommand(sender, command, label, args);
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender, Command command, String alias, String[] args) {
        return PaperBridgeCommands.suggestions(sender, args);
    }
}
