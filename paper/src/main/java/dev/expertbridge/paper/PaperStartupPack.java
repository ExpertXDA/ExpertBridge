package dev.expertbridge.paper;

import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.Subscription;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Offers an optional server pack during Bridge enrollment, with a timed vanilla fallback. */
final class PaperStartupPack implements Listener {
    private static final String CONFIG = "resources.optional-startup-pack.";
    private static final long VANILLA_FALLBACK_TICKS = 100;

    private final BridgePlugin plugin;
    private final BridgeClients clients;
    private record Offer(UUID id, String url, byte[] sha1, String prompt) {}

    private final Offer explicit;
    private final PaperConfiguredPack configured;
    private final Map<UUID, Object> deferred = new HashMap<>();
    private final Set<UUID> offered = new HashSet<>();

    private PaperStartupPack(BridgePlugin plugin, BridgeClients clients, Offer explicit,
                             PaperConfiguredPack configured) {
        this.plugin = plugin;
        this.clients = clients;
        this.explicit = explicit;
        this.configured = configured;
    }

    static Subscription register(BridgePlugin plugin, PaperBridgeRuntime runtime) {
        var api = runtime.api();
        var configured = runtime.hasLocalEnrollment() ? configuredPack(plugin) : null;
        var explicit = explicitPack(plugin);
        if (configured == null && explicit == null) return () -> {};
        var pack = new PaperStartupPack(plugin, api.clients(), explicit, configured);
        plugin.getServer().getPluginManager().registerEvents(pack, plugin);
        for (var player : plugin.getServer().getOnlinePlayers()) pack.connected(player);
        if (configured != null) {
            runtime.initialEnrollmentOpened(id -> {
                if (!pack.deferred.containsKey(id)) return;
                var viewer = plugin.getServer().getPlayer(id);
                if (viewer != null) pack.offer(viewer);
            });
        }
        var events = api.clients().onSession(event -> {
            if (!event.connected()) return;
            boolean ready = event.state() == ClientState.ACTIVE && api.visuals().version(event.player()) >= 13;
            if (ready || event.state() == ClientState.DENIED) {
                var player = plugin.getServer().getPlayer(event.player());
                if (player != null) pack.offer(player);
            }
        });
        return () -> {
            events.close();
            if (configured != null) {
                runtime.initialEnrollmentOpened(unused -> {});
                configured.close();
            }
        };
    }

    private static PaperConfiguredPack configuredPack(BridgePlugin plugin) {
        if (!plugin.getServer().getBukkitVersion().startsWith("1.21.11-")
                || !plugin.getConfig().getBoolean("resources.coordinate-optional-server-pack", true)) return null;
        try {
            return new PaperConfiguredPack(plugin);
        } catch (ClassNotFoundException unsupported) {
            return null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            plugin.getLogger().info("Using the vanilla configuration resource pack path on this server build");
            return null;
        }
    }

    private static Offer explicitPack(BridgePlugin plugin) {
        var config = plugin.getConfig();
        String url = config.getString(CONFIG + "url", "").trim();
        if (url.isEmpty()) return null;
        try {
            var uri = URI.create(url);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null)
                throw new IllegalArgumentException("Expected an HTTP(S) URL");
            String id = config.getString(CONFIG + "id", "").trim();
            UUID uuid = UUID.fromString(id);
            if (!uuid.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException("Expected a complete UUID");
            byte[] sha1 = HexFormat.of().parseHex(config.getString(CONFIG + "sha1", "").trim());
            if (sha1.length != 20) throw new IllegalArgumentException("Expected a 40-digit SHA-1");
            return new Offer(uuid, uri.toASCIIString(), sha1, config.getString(CONFIG + "prompt"));
        } catch (IllegalArgumentException invalid) {
            plugin.getLogger().warning("Invalid optional startup pack. Check its URL, UUID and SHA-1.");
            return null;
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        connected(event.getPlayer());
    }

    private void connected(Player player) {
        Object packet = configured == null ? null : configured.take(player);
        if (packet != null) deferred.put(player.getUniqueId(), packet);
        if (packet != null || explicit != null) scheduleFallback(player);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        offered.remove(event.getPlayer().getUniqueId());
        deferred.remove(event.getPlayer().getUniqueId());
    }

    private void scheduleFallback(Player player) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            var id = player.getUniqueId();
            if (plugin.getServer().getPlayer(id) != player || offered.contains(id)) return;
            if (clients.state(id) == ClientState.CONSENT_PENDING) scheduleFallback(player);
            else offer(player);
        }, VANILLA_FALLBACK_TICKS);
    }

    private void offer(Player player) {
        var id = player.getUniqueId();
        Object packet = deferred.remove(id);
        if (packet == null && explicit == null || !offered.add(id)) return;
        boolean alreadySent = packet != null && configured.offer(player, packet, explicit == null ? null : explicit.id());
        if (explicit != null && !alreadySent)
            player.addResourcePack(explicit.id(), explicit.url(), explicit.sha1(), explicit.prompt(), false);
    }
}
