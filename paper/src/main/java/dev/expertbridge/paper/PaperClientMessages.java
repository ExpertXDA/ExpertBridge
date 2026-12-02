package dev.expertbridge.paper;

import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.ExpertBridgeApi.SessionEvent;
import dev.expertbridge.core.ModVersion;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

final class PaperClientMessages {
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
                && version.isPresent()
                && ModVersion.older(version.get(), recommended)
                && updateNotified.add(event.player())) {
            player.sendMessage(
                    ChatColor.AQUA
                            + (ru(player)
                                    ? "Доступно обновление ExpertBridge: "
                                    : "ExpertBridge update available: ")
                            + version.get().replaceAll("[\\p{Cntrl}]", "?")
                            + " → "
                            + recommended);
            download(player, clients.state(event.player()));
        }
    }

    void disconnected(UUID player) {
        updateNotified.remove(player);
    }

    private boolean ru(Player p) {
        return p.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
    }

    void download(Player p, ClientState state) {
        boolean ru = ru(p);
        String recommended =
                plugin.getConfig()
                        .getString(
                                "client.recommended-version", plugin.getDescription().getVersion());
        boolean update =
                clients.clientVersion(p.getUniqueId())
                        .map(actual -> ModVersion.older(actual, recommended))
                        .orElse(false);
        String v =
                update
                        ? recommended
                        : plugin.getConfig().getString("client.minimum-version", ModVersion.DEFAULT_CLIENT_MINIMUM);
        p.sendMessage(
                ChatColor.AQUA
                        + (update
                                ? (ru ? "Обнови ExpertBridge до " : "Update ExpertBridge to ") + v
                                : state == ClientState.OUTDATED || state == ClientState.INCOMPATIBLE
                                        ? (ru
                                                        ? "Твоя версия ExpertBridge несовместима; нужна "
                                                        : "Your ExpertBridge version is incompatible; required: ")
                                                + v
                                        : (ru
                                                        ? "Для дополнительных возможностей сервера нужен ExpertBridge "
                                                        : "Additional server features require ExpertBridge ")
                                                + v));
        var row =
                new TextComponent(
                        ru ? "Скачай мод под свой загрузчик: " : "Download for your loader: ");
        row.setColor(ChatColor.WHITE);
        boolean any = false;
        for (String loader : List.of("fabric", "forge", "neoforge")) {
            String url = plugin.getConfig().getString("client.download-links." + loader, "").trim();
            if (url.isEmpty()) continue;
            try {
                URI uri = URI.create(url);
                if (!"https".equalsIgnoreCase(uri.getScheme())
                        || uri.getHost() == null
                        || uri.getUserInfo() != null) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Invalid HTTPS download URL for " + loader);
                continue;
            }
            var link =
                    new TextComponent(
                            (any ? " · " : "")
                                    + switch (loader) {
                                        case "fabric" -> "Fabric";
                                        case "forge" -> "Forge";
                                        default -> "NeoForge";
                                    });
            link.setColor(ChatColor.LIGHT_PURPLE);
            link.setUnderlined(true);
            link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
            row.addExtra(link);
            any = true;
        }
        if (any) p.spigot().sendMessage(row);
        else
            p.sendMessage(
                    ru
                            ? "Администратор ещё не настроил ссылки на мод."
                            : "The administrator has not configured download links yet.");
        p.sendMessage(
                ru
                        ? "После установки перезапусти Minecraft. Без мода некоторые действия могут быть доступны через запасное управление."
                        : "Restart Minecraft after installation. Some actions may have fallback controls without the mod.");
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
