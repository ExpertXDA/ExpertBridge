package dev.expertbridge.paper;

import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.ExpertBridgeApi.SessionEvent;
import dev.expertbridge.core.ModVersion;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

final class PaperClientMessages {
    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}");
    private static final Method CLIENT_BRAND = clientBrandMethod();

    enum Loader {
        FABRIC("Fabric"), NEOFORGE("NeoForge"), FORGE("Forge");

        final String label;

        Loader(String label) { this.label = label; }
        String id() { return name().toLowerCase(Locale.ROOT); }

        static Loader forBrand(String brand) {
            if (brand != null) {
                for (Loader loader : values()) if (loader.id().equalsIgnoreCase(brand)) return loader;
            }
            return null;
        }
    }

    private final BridgePlugin plugin;
    private final BridgeClients clients;
    private final Set<UUID> updateNotified = new HashSet<>();

    PaperClientMessages(BridgePlugin plugin, BridgeClients clients) {
        this.plugin = plugin;
        this.clients = clients;
    }

    void sessionChanged(SessionEvent event) {
        if (!event.connected()) return;
        var player = Bukkit.getPlayer(event.player());
        var version = clients.clientVersion(event.player());
        String recommended =
                plugin.getConfig()
                        .getString(
                                "client.recommended-version", plugin.getDescription().getVersion());
        if (player != null
                && plugin.getConfig().getBoolean("client.notify-updates", true)
                && !plugin.clientAdmissionPending(player)
                && version.isPresent()
                && ModVersion.older(version.get(), recommended)
                && updateNotified.add(event.player())) {
            download(player, clients.state(event.player()));
        }
    }

    void disconnected(UUID player) {
        updateNotified.remove(player);
    }

    static boolean ru(Player p) {
        return p.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
    }

    void download(Player p, ClientState state) {
        download(p, state, false);
    }

    void announceVoiceVersion(Player player) {
        var config = plugin.getConfig();
        String version = config.getString("multimedia.voice-join-version", "").strip();
        if (!config.getBoolean("multimedia.enabled", true) || !config.getBoolean("multimedia.audio", true)
                || !GitHubBridgeReleases.isStableVersion(version)) return;
        String repository = config.getString("client.download-repository", GitHubBridgeReleases.REPOSITORY).trim();
        var page = resolveRequiredDownload(repository, version, config.getString("client.required-download-url"));
        boolean russian = ru(player);
        var message = new TextComponent(russian ? "Для голосового чата нужен " : "Voice chat requires ");
        message.setColor(ChatColor.GRAY);
        var link = new TextComponent("ExpertBridge " + version);
        link.setColor(ChatColor.AQUA);
        link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, page.toString()));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(russian ? "Открыть страницу релиза" : "Open release page")));
        message.addExtra(link);
        player.spigot().sendMessage(message);
    }

    void announceInstalled(Player player) {
        showDownloads(player, ru(player) ? "Сервер обновил ExpertBridge" : "The server updated ExpertBridge", false);
    }

    void download(Player p, ClientState state, boolean allLoaders) {
        boolean ru = ru(p);
        String tip = state == ClientState.OUTDATED || state == ClientState.INCOMPATIBLE
                ? (ru ? "Обнови ExpertBridge для этого сервера" : "Update ExpertBridge for this server")
                : (ru ? "Скачать ExpertBridge" : "Download ExpertBridge");
        showDownloads(p, tip, allLoaders);
    }

    private void showDownloads(Player player, String title, boolean allLoaders) {
        boolean russian = ru(player);
        var config = plugin.getConfig();
        String version = plugin.getDescription().getVersion();
        String repository = config.getString("client.download-repository", GitHubBridgeReleases.REPOSITORY).trim();
        Map<Loader, URI> links = new EnumMap<>(Loader.class);
        for (Loader loader : Loader.values()) {
            String override = config.getString("client.download-links." + loader.id(), "").trim();
            URI url = resolveDownload(repository, version, loader, override);
            if (url != null) links.put(loader, url);
        }
        if (links.isEmpty()) {
            player.sendMessage(ChatColor.YELLOW + (russian ? "Ссылки на мод для этого сервера пока не настроены."
                    : "Download links for this server are not available yet."));
            return;
        }
        player.sendMessage(ChatColor.AQUA + title + ChatColor.GRAY + " · Minecraft " + plugin.getDescription().getAPIVersion());
        player.spigot().sendMessage(downloadRow(links, allLoaders ? null : Loader.forBrand(brand(player)), russian));
        player.sendMessage(ChatColor.GRAY + (russian ? "Положи JAR в папку mods и перезапусти Minecraft."
                : "Put the JAR in your mods folder and restart Minecraft."));
    }

    static URI resolveDownload(String repository, String version, Loader loader, String override) {
        URI custom = httpsUrl(override);
        if (custom != null) return custom;
        repository = currentRepository(repository);
        if (!REPOSITORY.matcher(repository).matches() || !GitHubBridgeReleases.isStableVersion(version)) return null;
        return URI.create("https://github.com/" + repository + "/releases/download/v" + version
                + "/expertbridge-" + version + "-" + loader.id() + ".jar");
    }

    static URI resolveRequiredDownload(String repository, String version, String override) {
        URI custom = httpsUrl(override);
        if (custom != null) return custom;
        repository = currentRepository(repository);
        if (!REPOSITORY.matcher(repository).matches()) repository = GitHubBridgeReleases.REPOSITORY;
        String releases = "https://github.com/" + repository + "/releases";
        return URI.create(GitHubBridgeReleases.isStableVersion(version) ? releases + "/tag/v" + version : releases);
    }

    private static String currentRepository(String repository) {
        return "ExpertXDA/ExpertBridge-3".equalsIgnoreCase(repository) ? GitHubBridgeReleases.REPOSITORY : repository;
    }

    private static URI httpsUrl(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI candidate = URI.create(value.trim());
            if ("https".equalsIgnoreCase(candidate.getScheme()) && candidate.getHost() != null
                    && candidate.getUserInfo() == null) return candidate;
        } catch (IllegalArgumentException ignored) {
            // Use the official release for an invalid override.
        }
        return null;
    }

    static TextComponent downloadRow(Map<Loader, URI> links, Loader preferred, boolean russian) {
        var row = new TextComponent();
        if (preferred != null && links.containsKey(preferred)) {
            row.addExtra(downloadButton(preferred, links.get(preferred), russian, true));
            if (links.size() > 1) {
                row.addExtra(new TextComponent("  "));
                var other = new TextComponent(russian ? "[Другие загрузчики]" : "[Other loaders]");
                other.setColor(ChatColor.GRAY);
                other.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/expertbridge download all"));
                row.addExtra(other);
            }
        } else {
            for (Loader loader : Loader.values()) {
                if (!links.containsKey(loader)) continue;
                if (row.getExtra() != null) row.addExtra(new TextComponent("  "));
                row.addExtra(downloadButton(loader, links.get(loader), russian, false));
            }
        }
        return row;
    }

    private static TextComponent downloadButton(Loader loader, URI url, boolean russian, boolean preferred) {
        String label = preferred ? (russian ? "Скачать для " : "Download for ") + loader.label : loader.label;
        var button = new TextComponent("[" + label + "]");
        button.setColor(preferred ? ChatColor.GREEN : ChatColor.AQUA);
        button.setUnderlined(true);
        button.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url.toString()));
        button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(
                (russian ? "Скачать JAR для " : "Download the JAR for ") + loader.label)));
        return button;
    }

    private static Method clientBrandMethod() {
        try { return Player.class.getMethod("getClientBrandName"); }
        catch (NoSuchMethodException unavailableOnSpigot) { return null; }
    }

    private static String brand(Player player) {
        if (CLIENT_BRAND == null) return null;
        try { return (String) CLIENT_BRAND.invoke(player); }
        catch (ReflectiveOperationException unavailable) { return null; }
    }

    String status(Player p) {
        return "ExpertBridge: "
                + p.getName()
                + " | "
                + clients.state(p.getUniqueId())
                + " | Mod: "
                + clients.clientVersion(p.getUniqueId()).orElse("unknown")
                + " | Recommended: "
                + plugin.getConfig()
                        .getString(
                                "client.recommended-version", plugin.getDescription().getVersion());
    }
}
