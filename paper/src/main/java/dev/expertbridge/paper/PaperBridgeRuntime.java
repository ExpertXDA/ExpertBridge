package dev.expertbridge.paper;

import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.ModVersion;
import dev.expertbridge.core.RemoteApi;
import dev.expertbridge.core.ServerAnimations;
import dev.expertbridge.core.Wire;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/** Owns the active Paper transport and the services bound to it. */
final class PaperBridgeRuntime {
    // Leaf's isPrimaryThread() also accepts world tick workers.
    private final Thread ownerThread = Thread.currentThread();
    private final BridgePlugin plugin;
    private final BridgeServer standalone;
    private final RemoteApi remote;
    private final PaperMultimedia multimedia;
    private final PaperItemStores itemStores;
    private ServerAnimations animations;
    private boolean outboundClosed;

    PaperBridgeRuntime(BridgePlugin plugin, BiConsumer<Player, ClientState> warnClient) {
        this.plugin = plugin;
        var config = plugin.getConfig();
        if (!config.getString("client.missing-client-policy", "WARN_AND_FALLBACK")
                .equals("WARN_AND_FALLBACK")) {
            throw new IllegalArgumentException(
                    "Supported missing-client-policy: WARN_AND_FALLBACK");
        }
        if (config.getInt("protocol.min") != 1 || config.getInt("protocol.max") != 1) {
            throw new IllegalArgumentException("This build implements only protocol 1");
        }
        String serverId = config.getString("identity.server-id", "survival");
        itemStores = new PaperItemStores(plugin, serverId);
        if (config.getBoolean("proxy.enabled", false)) {
            standalone = null;
            multimedia = null;
            remote =
                    new RemoteApi(
                            serverId,
                            config.getString("proxy.shared-secret", ""),
                            (id, bytes) -> send(id, InternalWire.CHANNEL, bytes),
                            this::listenerFailed);
            remote.installItemStores(itemStores);
            plugin.getLogger().info("Outbound transport mode: LEGACY (Paper proxy relay; async preparation and protected dispatch are not configured here)");
            return;
        }

        remote = null;
        String minimum = config.getString("client.minimum-version", ModVersion.DEFAULT_CLIENT_MINIMUM);
        if (config.getBoolean("client.required") && !PaperClientRequirement.meetsMinimum(minimum)) {
            minimum = PaperClientRequirement.MINIMUM_VERSION;
        }
        standalone =
                new BridgeServer(
                        config.getString("identity.network-id", "standalone"),
                        serverId,
                        minimum,
                        config.getInt("limits.max-actions-per-player", 128),
                        config.getInt("limits.max-input-events-per-second", 40),
                        config.getLong("protocol.handshake-timeout-ms", 5000),
                        new BridgeServer.Transport() {
                            @Override
                            public void send(UUID id, byte[] data) {
                                PaperBridgeRuntime.this.send(id, Wire.CHANNEL, data);
                            }

                            @Override
                            public void warn(UUID id, ClientState state) {
                                var player = Bukkit.getPlayer(id);
                                if (player != null) warnClient.accept(player, state);
                            }
                        },
                        PaperBridgeRuntime::now,
                        this::listenerFailed, config.getBoolean("transport.async-preparation", true));
        standalone.installItemStores(itemStores);
        standalone.warningOnce(config.getBoolean("client.warning-once-per-network-session", true));
        standalone.cinematicDimensions(id -> {
            var player = Bukkit.getPlayer(id);
            return player == null ? null : player.getWorld().getKey().toString();
        });
        standalone.manifestBudget(config.getInt("limits.max-manifest-bytes", 65536));
        standalone.resourceProfileTimeouts(config.getLong("resources.startup-idle-ms", 60_000),
                config.getLong("resources.startup-watchdog-ms", 180_000));
        PaperAnimationTracking.create().ifPresent(this::installAnimations);
        standalone.installPhysics();
        if(config.getBoolean("transport.async-protected-dispatch",true))standalone.configureProtectedOutbox();
        multimedia = config.getBoolean("multimedia.enabled", true) ? new PaperMultimedia(plugin, standalone) : null;
        plugin.getLogger().info("Outbound transport mode: " + standalone.outboundRuntimeMode() + " (Paper standalone)");
    }

    private void installAnimations(PaperAnimationTracking tracking) {
        animations =
                new ServerAnimations(
                        PaperBridgeRuntime::now,
                        standalone::sendProtectedVisual,
                        tracking::resolve,
                        name ->
                                Arrays.stream(Bukkit.getPluginManager().getPlugins())
                                        .anyMatch(
                                                consumer ->
                                                        consumer.isEnabled()
                                                                && consumer.getName()
                                                                        .equalsIgnoreCase(name)),
                        error ->
                                plugin.getLogger()
                                        .log(Level.WARNING, "Animation adapter failed", error));
        standalone.installAnimations(animations);
    }

    ExpertBridgeApi api() {
        return standalone != null ? standalone : remote;
    }

    PaperItemStores itemStores() { return itemStores; }

    boolean hasLocalEnrollment() {
        return standalone != null;
    }

    void initialEnrollmentOpened(java.util.function.Consumer<UUID> listener) {
        standalone.initialEnrollmentOpened(listener);
    }

    void finishNativePackBatch(UUID player) {
        api().visuals().finishVanillaPackBatch(player);
    }

    ServerAnimations animations() {
        return animations;
    }

    boolean isOwnerThread() {
        return Thread.currentThread() == ownerThread;
    }

    void connect(UUID player) {
        if (remote != null) remote.join(player);
        else standalone.connect(player);
    }

    void disconnect(UUID player) {
        if (multimedia != null) multimedia.playerGone(player);
        if (remote != null) remote.quit(player);
        else standalone.disconnect(player);
    }

    void receive(String channel, UUID player, byte[] data) {
        if (data.length > Wire.MAX_BYTES) return;
        if (remote != null && channel.equals(InternalWire.CHANNEL)) remote.receive(player, data);
        else if (standalone != null && channel.equals(Wire.CHANNEL))
            standalone.receive(player, data);
    }

    void tick() {
        if (standalone != null) standalone.tick();
        else remote.tick();
        if (multimedia != null) multimedia.tick();
    }

    void prepareBlockFramesAtTickEnd(PaperCustomBlocks blocks) {
        if (standalone != null && isOwnerThread()
                && standalone.outboundRuntimeMode() == BridgeServer.OutboundRuntimeMode.ASYNC_PREPARATION_AND_PROTECTED_DISPATCH
                && blocks.flushChangedModels()) standalone.preparePendingBlockFrames();
    }

    void releaseMultimedia(String consumer) { if (multimedia != null) multimedia.release(consumer); }
    void releaseCinematics(String consumer) { if (standalone != null) standalone.releaseCinematics(consumer); }
    void closeMultimedia() { if (multimedia != null) multimedia.close(); }
    String multimediaStatus() { return multimedia == null ? "Multimedia unavailable" : multimedia.status(); }

    void voiceSharing(org.bukkit.entity.Player player, String[] args) {
        if (multimedia == null) player.sendMessage("Multimedia unavailable");
        else multimedia.voiceSharing(player, args);
    }

    void closeOutboundPreparation(){outboundClosed=true;if(standalone!=null)standalone.closeOutboundPreparation();}

    void stopOutboundWorkers() {
        if (standalone != null) standalone.interruptOutboundWorkers();
    }

    private void send(UUID id, String channel, byte[] data) {
        if(outboundClosed)throw new IllegalStateException("Plugin transport disabled");
        if (!isOwnerThread()) throw new IllegalStateException("Plugin transport requires owner thread");
        var player = Bukkit.getPlayer(id);
        if (player == null) throw new IllegalStateException("Plugin transport recipient disconnected");
        player.sendPluginMessage(plugin, channel, data);
    }

    private void listenerFailed(RuntimeException error) {
        plugin.getLogger().log(Level.SEVERE, "API listener failed", error);
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
