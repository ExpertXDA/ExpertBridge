package dev.expertbridge.paper;

import dev.expertbridge.api.CreativeCatalog;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.core.CreativeWire;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

final class PaperCreativeCatalog implements CreativeCatalog, Listener {
    private record Prepared(Tab tab, List<String> previews) {}
    private record Session(UUID ticket, List<Entry> entries, int sequence) {}

    private final Plugin plugin;
    private final Map<String, List<Prepared>> registrations = new LinkedHashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Long> requests = new HashMap<>();
    private final Map<UUID, Long> grants = new HashMap<>();

    PaperCreativeCatalog(Plugin plugin) {
        this.plugin = plugin;
        var messenger = plugin.getServer().getMessenger();
        messenger.registerIncomingPluginChannel(plugin, CreativeWire.CHANNEL, this::receive);
        messenger.registerOutgoingPluginChannel(plugin, CreativeWire.CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override public Subscription register(String pluginName, List<Tab> tabs) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Creative catalog registration requires the server thread");
        var consumer = Bukkit.getPluginManager().getPlugin(pluginName);
        if (consumer == null || !consumer.isEnabled() || registrations.containsKey(pluginName))
            throw new IllegalArgumentException("Invalid creative catalog owner " + pluginName);
        var existing = registrations.values().stream().flatMap(List::stream).map(Prepared::tab).toList();
        var all = new ArrayList<>(existing);
        all.addAll(tabs);
        if (all.size() > CreativeWire.MAX_TABS || all.stream().map(Tab::id).distinct().count() != all.size()
                || all.stream().mapToInt(tab -> tab.entries().size()).sum() > CreativeWire.MAX_ENTRIES)
            throw new IllegalArgumentException("Invalid creative catalog size or duplicate tab ID");
        var prepared = tabs.stream().map(tab -> new Prepared(tab, tab.entries().stream().map(entry -> {
            var source = PaperItems.decode(entry.preview());
            var icon = ItemStack.of(source.getType());
            var meta = source.getItemMeta();
            icon.editMeta(display -> {
                if (meta.hasItemName()) display.itemName(meta.itemName());
                if (meta.hasDisplayName()) display.displayName(meta.displayName());
                if (meta.hasItemModel()) display.setItemModel(meta.getItemModel());
                var key = new org.bukkit.NamespacedKey("expertbridge", "custom_item_type");
                var id = meta.getPersistentDataContainer().get(key, org.bukkit.persistence.PersistentDataType.STRING);
                if (id != null) display.getPersistentDataContainer().set(key, org.bukkit.persistence.PersistentDataType.STRING, id);
                if (meta.hasCustomModelDataComponent()) display.setCustomModelDataComponent(meta.getCustomModelDataComponent());
                if (meta instanceof PotionMeta sourcePotion && display instanceof PotionMeta previewPotion) {
                    if (sourcePotion.getBasePotionType() != null) previewPotion.setBasePotionType(sourcePotion.getBasePotionType());
                    if (sourcePotion.hasColor()) previewPotion.setColor(sourcePotion.getColor());
                }
            });
            String json = PaperItems.json(icon);
            if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > CreativeWire.MAX_ITEM)
                throw new IllegalArgumentException("Creative preview too large for " + entry.id());
            return json;
        }).toList())).toList();
        registrations.put(pluginName, prepared);
        sessions.clear();
        return () -> {
            if (registrations.remove(pluginName, prepared)) sessions.clear();
        };
    }

    private void receive(String channel, Player player, byte[] bytes) {
        // Client requests are fixed-format and cannot carry item definitions.
        if (bytes.length != 17 && bytes.length != 23) return;
        CreativeWire.Frame frame;
        try { frame = CreativeWire.decode(bytes); }
        catch (IllegalArgumentException invalid) { return; }
        if (frame instanceof CreativeWire.Request request) snapshot(player, request);
        else if (frame instanceof CreativeWire.Grant grant) grant(player, grant);
    }

    private boolean mayUse(Player player) {
        return player.isOnline() && player.getGameMode() == GameMode.CREATIVE
                && player.hasPermission("expertbridge.creative.catalog");
    }

    private boolean rateLimited(Map<UUID, Long> timestamps, Player player, long millis) {
        UUID id = player.getUniqueId();
        long now = System.nanoTime();
        Long previous = timestamps.get(id);
        if (previous != null && now - previous < millis * 1_000_000L) return true;
        timestamps.put(id, now);
        return false;
    }

    private void snapshot(Player player, CreativeWire.Request request) {
        if (rateLimited(requests, player, 850)) return;
        UUID viewer = player.getUniqueId();
        if (!mayUse(player)) {
            sessions.remove(viewer);
            send(player, new CreativeWire.Start(CreativeWire.EMPTY, 0));
            send(player, new CreativeWire.Done(CreativeWire.EMPTY));
            return;
        }
        var session = sessions.get(viewer);
        if (session != null && session.ticket().equals(request.ticket())) {
            send(player, new CreativeWire.Current(session.ticket()));
            return;
        }
        var tabs = registrations.values().stream().flatMap(List::stream).toList();
        var ticket = UUID.randomUUID();
        var entries = new ArrayList<Entry>();
        send(player, new CreativeWire.Start(ticket, tabs.size()));
        for (int i = 0; i < tabs.size(); i++) {
            var prepared = tabs.get(i);
            String icon = prepared.tab().icon().value();
            for (int j = 0; j < prepared.tab().entries().size(); j++) {
                if (!prepared.tab().icon().equals(prepared.tab().entries().get(j).id())) continue;
                icon = CreativeWire.entryIcon(entries.size() + j);
                break;
            }
            var page = new ArrayList<CreativeWire.Row>();
            for (int j = 0; j < prepared.previews().size(); j++) {
                page.add(new CreativeWire.Row(entries.size(), prepared.previews().get(j)));
                entries.add(prepared.tab().entries().get(j));
                if (page.size() == CreativeWire.PAGE_SIZE || j == prepared.previews().size() - 1) {
                    send(player, new CreativeWire.Page(ticket, i, prepared.tab().title(), icon, page));
                    page.clear();
                }
            }
        }
        sessions.put(viewer, new Session(ticket, List.copyOf(entries), 0));
        send(player, new CreativeWire.Done(ticket));
    }

    private void grant(Player player, CreativeWire.Grant grant) {
        if (!mayUse(player) || rateLimited(grants, player, 45)) return;
        UUID viewer = player.getUniqueId();
        var session = sessions.get(viewer);
        if (session == null || !session.ticket().equals(grant.ticket()) || grant.entry() >= session.entries().size()
                || grant.sequence() <= session.sequence()) return;
        sessions.put(viewer, new Session(session.ticket(), session.entries(), grant.sequence()));
        var entry = session.entries().get(grant.entry());
        try {
            var issued = entry.create().apply(viewer);
            send(player, new CreativeWire.Issued(grant.ticket(), grant.sequence(),
                    issued == null ? "" : PaperItems.json(PaperItems.decode(issued))));
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Unable to issue creative entry " + entry.id(), error);
        }
    }

    private void send(Player player, CreativeWire.Frame frame) {
        player.sendPluginMessage(plugin, CreativeWire.CHANNEL, CreativeWire.encode(frame));
    }

    @EventHandler public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        sessions.remove(id);
        requests.remove(id);
        grants.remove(id);
    }
}
