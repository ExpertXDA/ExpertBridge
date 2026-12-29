package dev.expertbridge.paper;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import dev.expertbridge.api.Blueprints;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.CustomItems;
import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.NetworkVisuals;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.OwnerOnlyFile;
import dev.expertbridge.core.ServerBlueprints;
import dev.expertbridge.core.ServerContentRegistry;
import dev.expertbridge.core.ServerNetworkVisuals;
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
    private PaperClientRequirement clientRequirement;
    private PaperBridgeCommands commands;
    private PaperBridgeUpdates updates;
    private Subscription startupPack;
    private ServerBlueprints blueprints;
    private ServerNetworkVisuals networkVisuals;
    private PaperCustomBlocks customBlocks;
    private PaperCustomItems customItems;
    private PaperCustomMobs customMobs;

    @Override
    public void onEnable() {
        prepareConfig();
        runtime = new PaperBridgeRuntime(this, (player, state) -> {
            if (!clientAdmissionPending(player)) messages.download(player, state);
        });
        var api = runtime.api();
        messages = new PaperClientMessages(this, api.clients());
        api.clients().onSession(messages::sessionChanged);
        updates = new PaperBridgeUpdates(this, messages);
        if (getConfig().getBoolean("client.required")) {
            clientRequirement = new PaperClientRequirement(this, api.clients(), updates::join);
            getServer().getPluginManager().registerEvents(clientRequirement, this);
            getServer().getScheduler().runTaskTimer(this, clientRequirement::tick, 5, 5);
        }
        commands = new PaperBridgeCommands(this, api.clients(), messages, runtime.animations(), api.visuals(), updates);

        var messenger = getServer().getMessenger();
        messenger.registerIncomingPluginChannel(this, InternalWire.CHANNEL, this);
        messenger.registerOutgoingPluginChannel(this, InternalWire.CHANNEL);
        messenger.registerIncomingPluginChannel(this, Wire.CHANNEL, this);
        messenger.registerOutgoingPluginChannel(this, Wire.CHANNEL);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(runtime.itemStores(), this);
        getServer()
                .getServicesManager()
                .register(ExpertBridgeApi.class, api, this, ServicePriority.Normal);
        java.util.function.Predicate<String> ownerEnabled =
                name -> java.util.Arrays.stream(getServer().getPluginManager().getPlugins())
                        .anyMatch(consumer -> consumer.isEnabled() && consumer.getName().equalsIgnoreCase(name));
        java.util.function.Function<java.util.UUID, String> dimension = viewer -> {
            var player = Bukkit.getPlayer(viewer);
            return player == null ? null : player.getWorld().getKey().toString();
        };
        var content = new ServerContentRegistry();
        getServer().getServicesManager().register(ContentRegistry.class, content, this, ServicePriority.Normal);
        blueprints = new ServerBlueprints(api.worldVisuals(), ownerEnabled, dimension, content);
        getServer().getServicesManager().register(Blueprints.class, blueprints, this, ServicePriority.Normal);
        getServer().getScheduler().runTaskTimer(this, blueprints::refresh, 20, 20);
        getServer().getScheduler().runTaskTimer(this, blueprints::advanceFormations, 1, 1);
        networkVisuals = new ServerNetworkVisuals(api.worldVisuals(), ownerEnabled, dimension, content);
        getServer().getServicesManager().register(NetworkVisuals.class, networkVisuals, this, ServicePriority.Normal);
        getServer().getScheduler().runTaskTimer(this, networkVisuals::refresh, 20, 20);
        customItems = new PaperCustomItems(this, content, ownerEnabled, api.visuals());
        getServer().getPluginManager().registerEvents(customItems, this);
        getServer().getPluginManager().registerEvents(new PaperCarrierRules(customItems), this);
        getServer().getScheduler().runTaskTimer(this, customItems::refreshEquipment, 10, 10);
        getServer().getServicesManager().register(CustomItems.class, customItems, this, ServicePriority.Normal);
        getServer().getServicesManager().register(dev.expertbridge.api.CreativeCatalog.class,
                new PaperCreativeCatalog(this), this, ServicePriority.Normal);
        customBlocks = new PaperCustomBlocks(this, content, api.worldVisuals(), customItems);
        getServer().getPluginManager().registerEvents(customBlocks, this);
        getServer().getScheduler().runTaskTimer(this, customBlocks::refreshModels, 5, 5);
        getServer().getServicesManager().register(CustomBlocks.class, customBlocks, this, ServicePriority.Normal);
        var customBiomes = new PaperCustomBiomes();
        getServer().getServicesManager().register(dev.expertbridge.api.CustomBiomes.class, customBiomes,
                this, ServicePriority.Normal);
        customMobs = new PaperCustomMobs(api.visuals(), content, customItems);
        getServer().getServicesManager().register(CustomMobs.class, customMobs, this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(customMobs, this);
        getServer().getScheduler().runTaskTimer(this, customMobs::refresh, 2, 2);
        startupPack = PaperStartupPack.register(this, runtime);
        var command = Objects.requireNonNull(getCommand("expertbridge"));
        command.setExecutor(this);
        command.setTabCompleter(this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                if (customItems.catalogChanged() | customBlocks.catalogChanged() | customMobs.catalogChanged())
                    PaperNativeCatalog.export(this, customItems, customBlocks, customMobs);
                customBiomes.publish();
                customBlocks.flushChangedModels();
                runtime.tick();
            } finally {
                customItems.flushPackOffers(runtime::finishNativePackBatch);
            }
        }, 1, 1);
        for (var player : Bukkit.getOnlinePlayers()) {
            if (clientRequirement != null) clientRequirement.join(player);
            runtime.connect(player.getUniqueId());
        }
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
        if (clientRequirement != null) clientRequirement.join(player);
        if (runtime.isOwnerThread()) {
            runtime.connect(id);
            if (clientRequirement == null) updates.join(player);
        }
        else getServer().getScheduler().runTask(this, () -> {
            if (Bukkit.getPlayer(id) == player) {
                runtime.connect(id);
                if (clientRequirement == null) updates.join(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void tickEnd(ServerTickEndEvent event) {
        if (runtime != null && customBlocks != null) runtime.prepareBlockFramesAtTickEnd(customBlocks);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        var player = e.getPlayer();
        var id = player.getUniqueId();
        if (clientRequirement != null) clientRequirement.quit(player);
        invalidateAnimation(player);
        if (runtime.isOwnerThread()) disconnect(id);
        else getServer().getScheduler().runTask(this, () -> {
            var current = Bukkit.getPlayer(id);
            if (current == null || current == player) disconnect(id);
        });
    }

    boolean clientAdmissionPending(Player player) {
        return clientRequirement != null && clientRequirement.pending(player);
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
        if (blueprints != null) blueprints.release(e.getPlugin().getName());
        if (networkVisuals != null) networkVisuals.release(e.getPlugin().getName());
        if (customBlocks != null) customBlocks.release(e.getPlugin().getName());
        if (customItems != null) customItems.release(e.getPlugin().getName());
        if (customMobs != null) customMobs.release(e.getPlugin().getName());
        runtime.releaseCinematics(e.getPlugin().getName());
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
        if (clientRequirement != null) cleanup.add(clientRequirement::close);
        if (startupPack != null) cleanup.add(startupPack::close);
        if (blueprints != null) cleanup.add(blueprints::close);
        if (networkVisuals != null) cleanup.add(networkVisuals::close);
        if (customBlocks != null) cleanup.add(customBlocks::close);
        if (customItems != null) cleanup.add(customItems::close);
        if (customMobs != null) cleanup.add(customMobs::close);
        if (runtime != null) {
            cleanup.add(runtime.itemStores()::close);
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
        if (args.length == 1 && args[0].equalsIgnoreCase("recover-items")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can recover their items.");
                return true;
            }
            var stores = runtime.itemStores();
            var id = player.getUniqueId();
            if (stores.phase(id) == dev.expertbridge.api.ItemStores.Phase.SETTLED && stores.recoveryStacks(id) == 0) {
                sender.sendMessage("Предметов для возврата нет.");
                return true;
            }
            var result = stores.claimRecovery(id);
            sender.sendMessage(switch (result) {
                case APPLIED -> "Предмет возвращён в инвентарь.";
                case FULL -> "Освободи место в инвентаре и повтори команду.";
                case BUSY -> "Заверши текущую операцию с предметом.";
                case DENIED -> "Возврат доступен в режиме выживания или приключения.";
                default -> "Автоматический возврат недоступен. Обратись к администратору.";
            });
            return true;
        }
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
