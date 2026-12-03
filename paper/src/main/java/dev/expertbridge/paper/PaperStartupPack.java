package dev.expertbridge.paper;

import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.Subscription;
import java.net.URI;
import java.util.HashSet;
import java.util.HexFormat;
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
    private final UUID id;
    private final String url;
    private final byte[] sha1;
    private final String prompt;
    private final Set<UUID> offered = new HashSet<>();

    private PaperStartupPack(BridgePlugin plugin, BridgeClients clients, UUID id, String url,
                             byte[] sha1, String prompt) {
        this.plugin = plugin;
        this.clients = clients;
        this.id = id;
        this.url = url;
        this.sha1 = sha1;
        this.prompt = prompt;
    }

    static Subscription register(BridgePlugin plugin, ExpertBridgeApi api) {
        var config = plugin.getConfig();
        String url = config.getString(CONFIG + "url", "").trim();
        if (url.isEmpty()) return () -> {};
        PaperStartupPack pack;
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
            pack = new PaperStartupPack(plugin, api.clients(), uuid, uri.toASCIIString(), sha1,
                    config.getString(CONFIG + "prompt"));
        } catch (IllegalArgumentException invalid) {
            plugin.getLogger().warning("Invalid optional startup pack. Check its URL, UUID and SHA-1.");
            return () -> {};
        }
        plugin.getServer().getPluginManager().registerEvents(pack, plugin);
        for (var player : plugin.getServer().getOnlinePlayers()) pack.scheduleFallback(player);
        return api.clients().onSession(event -> {
            if (!event.connected()) return;
            boolean ready = event.state() == ClientState.ACTIVE && api.visuals().version(event.player()) >= 13;
            if (ready || event.state() == ClientState.DENIED) {
                var player = plugin.getServer().getPlayer(event.player());
                if (player != null) pack.offer(player);
            }
        });
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        scheduleFallback(event.getPlayer());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        offered.remove(event.getPlayer().getUniqueId());
    }

    private void scheduleFallback(Player player) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (plugin.getServer().getPlayer(player.getUniqueId()) == player
                    && clients.state(player.getUniqueId()) != ClientState.CONSENT_PENDING) offer(player);
        }, VANILLA_FALLBACK_TICKS);
    }

    private void offer(Player player) {
        if (offered.add(player.getUniqueId())) player.addResourcePack(id, url, sha1, prompt, false);
    }
}
