package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Position;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.MultimediaControl;
import dev.expertbridge.core.MultimediaRelay;
import dev.expertbridge.core.MultimediaRouter;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;

/** Bridges the owner-thread game session to independently started media listeners. */
final class PaperMultimedia implements AutoCloseable {
    private final BridgePlugin plugin;
    private final BridgeServer bridge;
    private final MultimediaRouter router;
    private final EnumMap<Medium, Lane> lanes = new EnumMap<>(Medium.class);
    private final Map<UUID, MultimediaControl.Preference> sessions = new HashMap<>();
    private final Map<UUID, ExternalMultimedia.Link> externalLinks = new HashMap<>();
    private final EnumMap<Provider, ExternalMultimedia> external = new EnumMap<>(Provider.class);
    private final Map<UUID, MultimediaControl.AudioStatus> sentStatus = new HashMap<>();
    private final EnumMap<Provider, String> attachmentErrors = new EnumMap<>(Provider.class);
    private boolean unknownVanishWarned;
    private final String bindAddress;
    private final long idleNanos;
    private volatile boolean closed;
    private long providersAt;

    private static final class Lane {
        final int port;
        final int publicPort;
        CompletableFuture<MultimediaRelay> starting;
        MultimediaRelay relay;
        long idleSince;
        long failedAt;
        long pruneAt;
        Set<UUID> members = Set.of();

        Lane(int port, int publicPort) {
            if (port < 0 || port > 65_535 || publicPort < 0 || publicPort > 65_535)
                throw new IllegalArgumentException("Invalid multimedia port");
            this.port = port;
            this.publicPort = publicPort;
        }
    }

    PaperMultimedia(BridgePlugin plugin, BridgeServer bridge) {
        this.plugin = plugin;
        this.bridge = bridge;
        var config = plugin.getConfig();
        bindAddress = config.getString("multimedia.native.bind-address", "0.0.0.0");
        idleNanos = Duration.ofSeconds(Math.clamp(config.getInt("multimedia.idle-seconds", 20), 0, 3_600)).toNanos();
        for (var medium : Medium.values()) {
            String name = medium.name().toLowerCase(Locale.ROOT);
            if (config.getBoolean("multimedia." + name, true))
                lanes.put(medium, new Lane(config.getInt("multimedia.native." + name + "-port", medium == Medium.AUDIO ? 25566 : 25567),
                        config.getInt("multimedia.native." + name + "-public-port", 0)));
        }
        router = new MultimediaRouter(ignored -> { },
                error -> plugin.getLogger().warning("A multimedia API subscriber failed: " + error.getClass().getSimpleName()));
        router.replaceVoiceAudience(Map.of());
        bridge.configureMultimedia(router, this::preference, this::retire);
        if (lanes.containsKey(Medium.AUDIO)) {
            optional("voicechat", "simple-voice-chat", () -> SimpleVoiceMultimedia.register(plugin, router),
                    () -> new SimpleVoiceNative(plugin, router, bindAddress,
                            config.getInt("multimedia.native.svc-port", 24454), idleNanos,
                            config.getBoolean("multimedia.native.svc-groups", true)));
            optional("PlasmoVoice", "plasmo-voice", () -> PlasmoMultimedia.register(plugin, router),
                    () -> new PlasmoVoiceNative(plugin, router, bindAddress,
                            config.getInt("multimedia.native.plasmo-port", 24455), idleNanos));
            router.externalAvailable(id -> {
                var result = java.util.EnumSet.noneOf(Provider.class);
                for (var adapter : external.values()) if (adapter.canConnect(id)) result.add(adapter.provider());
                return result;
            });
        }
    }

    private void optional(String pluginName, String key, java.util.function.Supplier<ExternalMultimedia> installed,
                          java.util.function.Supplier<ExternalMultimedia> compatibility) {
        String mode = plugin.getConfig().getString("multimedia." + key, "AUTO").toUpperCase(Locale.ROOT);
        if (mode.equals("DISABLED")) return;
        if (!mode.equals("AUTO") && !mode.equals("EXTERNAL") && !mode.equals("NATIVE")) {
            plugin.getLogger().warning("Unsupported multimedia mode for " + key + ": " + mode);
            return;
        }
        boolean originalRunning = plugin.getServer().getPluginManager().isPluginEnabled(pluginName);
        if (mode.equals("NATIVE") && originalRunning) {
            plugin.getLogger().warning("Skipped native " + key + " because the original plugin owns its channels");
            return;
        }
        var factory = originalRunning ? installed : mode.equals("EXTERNAL") ? null : compatibility;
        if (factory == null) return;
        try {
            var adapter = factory.get();
            external.put(adapter.provider(), adapter);
        } catch (LinkageError | RuntimeException error) {
            plugin.getLogger().warning("Could not register " + key + " multimedia adapter (" + error.getClass().getSimpleName() + ")");
        }
    }

    private void preference(UUID player, MultimediaControl.Preference choice) {
        sessions.put(player, choice);
        router.nativeAvailable(player, lanes.keySet());
        providersAt = 0;
    }

    private synchronized void retire(UUID player) {
        sessions.remove(player);
        sentStatus.remove(player);
        var link = externalLinks.remove(player);
        if (link != null) link.close();
        for (var lane : lanes.values()) if (lane.relay != null) lane.relay.revoke(player);
        router.quit(player);
    }

    void playerGone(UUID player) { external.values().forEach(adapter -> adapter.playerGone(player)); }

    void voiceSharing(org.bukkit.entity.Player player, String[] args) {
        UUID id = player.getUniqueId();
        if (args.length == 1) {
            var room = router.externalVoiceRoom(id);
            if (room == null) {
                player.sendMessage("Join a Bridge-managed voice room through Simple Voice Chat or Plasmo Voice first.");
                return;
            }
            player.sendMessage("Raw microphone PCM for " + room.owner() + " via " + room.provider()
                    + " is " + (room.sharing() ? "enabled" : "disabled") + " in this room.");
            if (room.sharing()) player.sendMessage("Stop sharing with /expertbridge voice-share off");
            else player.sendMessage("Allow this room's plugin to process your raw microphone with "
                    + "/expertbridge voice-share allow " + room.channel());
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("off")) {
            router.revokeExternalVoice(id);
            player.sendMessage("Raw microphone sharing with room plugins is off.");
            return;
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("allow")) {
            UUID channel;
            try { channel = UUID.fromString(args[2]); }
            catch (IllegalArgumentException invalid) {
                player.sendMessage("Run /expertbridge voice-share for the current room ID.");
                return;
            }
            if (router.allowExternalVoice(id, channel)) {
                player.sendMessage("Raw microphone sharing is on for this room. Stop with /expertbridge voice-share off");
            } else {
                player.sendMessage("That voice room is unavailable. Run /expertbridge voice-share to check the current room.");
            }
            return;
        }
        player.sendMessage("Usage: /expertbridge voice-share [allow <room ID>|off]");
    }

    synchronized void tick() {
        if (closed) return;
        if (lanes.containsKey(Medium.AUDIO)) refreshAudience();
        long now = System.nanoTime();
        for (var entry : lanes.entrySet()) {
            var medium = entry.getKey();
            var lane = entry.getValue();
            var viewers = router.viewers(medium);
            // Assign providers to new audio participants before considering a native listener.
            if (medium == Medium.AUDIO && (providersAt == 0 || now - providersAt >= 500_000_000L
                    || !viewers.equals(lane.members))) {
                updateProviders(lane, externalViewers(viewers));
                providersAt = now;
            }
            tickLane(medium, lane, viewers, now);
        }
        for (var adapter : external.values()) adapter.tick(now);
    }

    /**
     * Snapshot Bukkit visibility on the server thread.  The router deliberately
     * never calls Player#canSee from a provider worker: vanish implementations are
     * free to keep thread-confined state, and a stale/unknown snapshot must deny
     * hidden audio instead of leaking it.
     */
    private void refreshAudience() {
        var online = java.util.List.copyOf(Bukkit.getOnlinePlayers());
        var hiddenByBukkit = new java.util.HashSet<UUID>();
        var visibility = new HashMap<UUID, Set<UUID>>();
        for (var receiver : online) {
            var visible = new java.util.HashSet<UUID>();
            for (var source : online) {
                UUID sourceId = source.getUniqueId();
                if (receiver == source || receiver.canSee(source)) visible.add(sourceId);
                else hiddenByBukkit.add(sourceId);
            }
            visibility.put(receiver.getUniqueId(), visible);
        }
        var unresolved = new java.util.HashSet<UUID>();
        for (var source : online) {
            if (!hiddenByBukkit.contains(source.getUniqueId()) && source.hasMetadata("vanished")
                    && source.getMetadata("vanished").stream().anyMatch(value -> value.asBoolean())) {
                unresolved.add(source.getUniqueId());
            }
        }
        if (!unresolved.isEmpty() && !unknownVanishWarned) {
            plugin.getLogger().warning("Vanish marks a player hidden without a Bukkit visibility policy. "
                    + "Their outgoing voice is blocked until listener visibility can be resolved.");
        }
        unknownVanishWarned = !unresolved.isEmpty();
        var snapshot = new HashMap<UUID, MultimediaRouter.AudienceState>();
        for (var receiver : online) {
            var visible = visibility.get(receiver.getUniqueId());
            visible.removeAll(unresolved);
            snapshot.put(receiver.getUniqueId(), new MultimediaRouter.AudienceState(
                    receiver.getGameMode() == GameMode.SPECTATOR, visible));
        }
        router.replaceVoiceAudience(snapshot);
    }

    private Set<UUID> externalViewers(Set<UUID> listeners) {
        // A stock Simple client needs a control connection before it can join a listed room.
        // Establishing this connection grants neither receive nor publish access to the room.
        if (!(external.get(Provider.SIMPLE_VOICE_CHAT) instanceof SimpleVoiceNative simple)) return listeners;
        var menus = router.voiceMenus().values();
        if (menus.isEmpty()) return listeners;
        var viewers = new java.util.HashSet<>(listeners);
        for (var player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (viewers.contains(id) || !simple.canConnect(id) || !SimpleVoiceGroups.permitted(player)
                    || provider(id) != Provider.SIMPLE_VOICE_CHAT) continue;
            for (var menu : menus) {
                try {
                    if (menu.visible(id)) {
                        viewers.add(id);
                        break;
                    }
                } catch (RuntimeException ignored) {
                    // A failed plug-in callback cannot authorize an invitation.
                }
            }
        }
        return viewers;
    }

    private void updateProviders(Lane audioLane, Set<UUID> viewers) {
        for (var player : Set.copyOf(externalLinks.keySet())) {
            if (!viewers.contains(player) || provider(player) != externalLinks.get(player).provider())
                externalLinks.remove(player).close();
        }
        for (var player : viewers) {
            if (externalLinks.containsKey(player)) continue;
            var selected = provider(player);
            var adapter = selected == null ? null : external.get(selected);
            if (adapter == null) continue;
            ExternalMultimedia.Link link;
            try { link = adapter.attach(player); }
            catch (RuntimeException | LinkageError failure) {
                String reason = failure.getClass().getSimpleName();
                if (!reason.equals(attachmentErrors.put(selected, reason)))
                    plugin.getLogger().warning("Multimedia provider " + selected + " failed to attach (" + reason + ")");
                continue;
            }
            if (link != null) {
                attachmentErrors.remove(selected);
                if (audioLane.relay != null) stopNative(Medium.AUDIO, audioLane, player);
                router.connect(player, Medium.AUDIO, link);
                externalLinks.put(player, link);
            }
        }
        sessions.forEach((id, session) -> {
            var caps = router.capabilities(id);
            int mask = 0;
            for (var available : caps.availableAudio()) mask |= 1 << available.ordinal();
            var status = new MultimediaControl.AudioStatus(session.epoch(), mask, caps.activeAudio());
            if (!status.equals(sentStatus.get(id)) && bridge.sendMultimedia(id, status, () -> sentStatus.remove(id, status)))
                sentStatus.put(id, status);
        });
    }

    private Provider provider(UUID player) {
        var session = sessions.get(player);
        var caps = router.capabilities(player);
        Provider preferred = session == null ? null : session.preferred();
        if (preferred != null && caps.availableAudio().contains(preferred)) return preferred;
        for (var candidate : Provider.values())
            if (candidate != Provider.NATIVE && caps.availableAudio().contains(candidate)) return candidate;
        return session != null ? Provider.NATIVE : null;
    }

    private void tickLane(Medium medium, Lane lane, Set<UUID> viewers, long now) {
        if (lane.starting != null && lane.starting.isDone()) {
            try { lane.relay = lane.starting.join(); }
            catch (RuntimeException error) {
                lane.failedAt = now;
                var cause = error.getCause();
                plugin.getLogger().warning("Could not start " + medium + " listener on configured port " + lane.port
                        + " (" + (cause == null ? error : cause).getClass().getSimpleName() + ")");
            }
            lane.starting = null;
        }
        boolean hasNativeViewers = viewers.stream().anyMatch(id -> sessions.containsKey(id)
                && (medium == Medium.VIDEO || !externalLinks.containsKey(id)));
        if (router.demand(medium) == 0 || !hasNativeViewers) {
            if (lane.idleSince == 0) lane.idleSince = now;
            if (lane.relay != null && now - lane.idleSince >= idleNanos) {
                var relay = lane.relay;
                lane.relay = null;
                Thread.startVirtualThread(relay::close);
            }
        } else {
            lane.idleSince = 0;
            if (lane.relay != null && !lane.relay.open()) lane.relay = null;
            if (lane.relay == null && lane.starting == null && (lane.failedAt == 0 || now - lane.failedAt >= 30_000_000_000L))
                start(medium, lane);
        }
        var relay = lane.relay;
        for (var previous : lane.members)
            if (!viewers.contains(previous)) stopNative(medium, lane, previous);
        lane.members = viewers;
        if (medium == Medium.AUDIO) {
            for (var id : viewers) {
                var player = Bukkit.getPlayer(id);
                if (player == null) continue;
                var location = player.getLocation();
                router.position(id, new Position(player.getWorld().getKey().toString(),
                        location.getX(), location.getY(), location.getZ()));
            }
        }
        if (relay == null || !hasNativeViewers || now - lane.pruneAt < 500_000_000L) return;
        lane.pruneAt = now;
        for (var viewer : viewers) {
            var session = sessions.get(viewer);
            if (session == null || medium == Medium.AUDIO && externalLinks.containsKey(viewer)) continue;
            var player = Bukkit.getPlayer(viewer);
            var origin = player == null ? null : player.getAddress();
            if (origin == null || origin.getAddress() == null) continue;
            var offer = relay.offer(viewer, session.epoch(), lane.publicPort, origin.getAddress());
            if (offer != null && !bridge.sendMultimedia(viewer, offer, () -> relay.cancel(offer))) relay.cancel(offer);
        }
    }

    private void stopNative(Medium medium, Lane lane, UUID player) {
        var session = sessions.get(player);
        if (session != null) bridge.sendMultimedia(player, new MultimediaControl.Stop(session.epoch(), medium), () -> { });
        if (lane.relay != null) lane.relay.revoke(player);
    }

    private void start(Medium medium, Lane lane) {
        var started = new CompletableFuture<MultimediaRelay>();
        lane.starting = started;
        Thread.startVirtualThread(() -> {
            try {
                var certificate = PaperMediaCertificate.generate();
                var relay = new MultimediaRelay(router, medium, certificate.context(), certificate.fingerprint(),
                        new InetSocketAddress(bindAddress, lane.port));
                started.complete(relay);
            } catch (Exception failure) {
                started.completeExceptionally(failure);
            }
        });
    }

    void release(String pluginName) { router.release(pluginName); }

    synchronized String status() {
        var status = new java.util.StringJoiner(", ", "Multimedia native: ", "");
        for (var entry : lanes.entrySet()) {
            var lane = entry.getValue();
            var relay = lane.relay;
            status.add(entry.getKey() + "=" + (relay != null ? "listening on " + relay.port() + " (" + relay.connected() + " connected)"
                    + " " + relay.diagnostics()
                    : lane.starting != null ? "starting" : lane.failedAt != 0 ? "idle or retrying after startup failure" : "idle"));
        }
        for (var error : attachmentErrors.entrySet()) status.add(error.getKey() + "=" + error.getValue());
        for (var adapter : external.values()) status.add(adapter.provider() + " (" + adapter.transportStatus() + ")");
        status.add(router.audioDiagnostics());
        return status.toString();
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        router.close();
        externalLinks.values().forEach(ExternalMultimedia.Link::close);
        external.values().forEach(ExternalMultimedia::close);
        for (var lane : lanes.values()) {
            if (lane.starting != null) lane.starting.thenAccept(MultimediaRelay::close);
            if (lane.relay != null) lane.relay.close();
        }
        sessions.clear();
    }
}
