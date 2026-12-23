package dev.expertbridge.contentdemo;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Cinematics;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.ItemStores.Result;
import dev.expertbridge.api.PreparedResourceBundle;
import dev.expertbridge.api.ResourceProfiles;
import dev.expertbridge.api.Uis;
import dev.expertbridge.api.Visuals;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Public-API-only consumer. The fabrication recipes are isolated demonstration data. */
public final class ContentDemo extends JavaPlugin implements Listener {
    private record Window(UUID session, String feedback) {}
    private record MapWindow(UUID session, boolean styled) {}
    private final Map<UUID, Window> windows = new HashMap<>();
    private final Map<UUID, MapWindow> mapWindows = new HashMap<>();
    private final Map<UUID, UUID> mapRequests = new HashMap<>();
    private final Set<UUID> slots = new HashSet<>();
    private final Set<UUID> huds = new HashSet<>();
    private final Set<UUID> dirtyHud = new HashSet<>();
    private final Set<UUID> pending = new HashSet<>();
    private ExpertBridgeApi bridge;
    private Uis.Owner views, signals;
    private Cinematics.Owner scenes;
    private DemoWorld world;
    private ResourceProfiles.Provider styleProvider;
    private StationInventory station;

    @Override public void onEnable() {
        bridge = Bukkit.getServicesManager().load(ExpertBridgeApi.class);
        if (bridge == null || !bridge.hasUis()) {
            getLogger().warning("A local ExpertBridge UI service is required");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        views = bridge.uis().register(DemoViews.NS);
        signals = bridge.uis().register(DemoViews.COMPANION_NS);
        if (bridge.hasCinematics()) scenes = bridge.cinematics().register(getName());
        if (bridge.hasResourceProfiles()) {
            PreparedResourceBundle style = bridge.visuals().prepareResourceBundle(styleArchive());
            styleProvider = bridge.resourceProfiles().provider(DemoViews.STYLE_NS);
            styleProvider.publish(new ResourceProfiles.Profile(DemoViews.STYLE, 1, List.of(
                    new ResourceProfiles.Entry(new ActionId(DemoViews.STYLE_NS + ":bundle"),
                            new ResourceProfiles.Bundle(DemoViews.STYLE_NS, style), List.of(), true,
                            style.size(), 4096, 1024))));
        }
        if (bridge.hasItemStores()) station = new StationInventory(this, bridge.itemStores());
        try {
            world = new DemoWorld(this, bridge, scenes);
            world.register();
        } catch (IOException | RuntimeException unavailable) {
            if (world != null) world.close();
            world = null;
            getLogger().warning("Relay world exhibit unavailable: " + unavailable.getMessage());
        }
        views.onAction(this::action);
        views.onClose(event -> {
            var window = windows.get(event.player());
            if (window != null && window.session().equals(event.session())) windows.remove(event.player());
            var map = mapWindows.get(event.player());
            if (map != null && map.session().equals(event.session())) mapWindows.remove(event.player());
        });
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 5, 5);
    }

    @Override public void onDisable() {
        if (world != null) world.close();
        if (scenes != null) scenes.close();
        if (signals != null) signals.close();
        if (views != null) views.close();
        if (station != null) station.close();
        if (styleProvider != null) styleProvider.close();
    }

    @EventHandler public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (world != null) world.close(id);
        windows.remove(id);
        mapWindows.remove(id);
        mapRequests.remove(id);
        if (styleProvider != null) styleProvider.release(id, DemoViews.STYLE);
        slots.remove(id);
        huds.remove(id);
        dirtyHud.remove(id);
        pending.remove(id);
        if (station != null) station.forget(id);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String alias, String[] arguments) {
        if (!(sender instanceof Player player) || arguments.length == 0) return false;
        UUID id = player.getUniqueId();
        String action = arguments[0].toLowerCase(Locale.ROOT);
        if (action.equals("close") && world != null) world.close(id);
        if (world != null && world.command(player, action)) return true;
        if (!bridge.uis().supported(id)) {
            player.sendMessage("ExpertBridge UI is unavailable for this client.");
            return true;
        }
        switch (action) {
            case "station" -> openStation(player);
            case "slots" -> {
                var snapshot = stationSnapshot(player);
                if (snapshot != null && views.inventory(id, DemoViews.slots(snapshot.state()))) {
                    slots.add(id);
                    player.sendMessage("Open your survival inventory to use the bench slots.");
                }
            }
            case "hud" -> {
                var snapshot = stationSnapshot(player);
                if (snapshot == null) return true;
                var state = snapshot.state();
                if (!bridge.uis().capabilities(id).orElseThrow().supports(DemoViews.hud(state, now()))) {
                    player.sendMessage("The bench HUD requires ExpertBridge UI schema 41.");
                    return true;
                }
                huds.add(id);
                updateHud(player, state);
            }
            case "map" -> {
                if (arguments.length > 1 && arguments[1].equalsIgnoreCase("styled")) {
                    UUID request = UUID.randomUUID();
                    mapRequests.put(id, request);
                    openStyledMap(player, request, 0);
                } else {
                    mapRequests.remove(id);
                    openMap(player, false);
                }
            }
            case "scene" -> playScene(player);
            case "close" -> {
                mapRequests.remove(id);
                closeWindow(id);
                views.removeInventory(id, DemoViews.SLOTS);
                views.removeHud(id, DemoViews.HUD);
                signals.removeHud(id, DemoViews.SIGNAL);
                huds.remove(id);
                dirtyHud.remove(id);
                slots.remove(id);
            }
            default -> { return false; }
        }
        return true;
    }

    private void openStation(Player player) {
        var id = player.getUniqueId();
        var snapshot = stationSnapshot(player);
        if (snapshot == null) return;
        mapRequests.remove(id);
        closeWindow(id);
        try {
            var session = views.open(id, DemoViews.station(snapshot.state(), now(), ""));
            windows.put(id, new Window(session, ""));
        } catch (IllegalStateException unavailable) {
            player.sendMessage("Close the current Bridge window before opening the bench.");
        }
    }

    private void closeWindow(UUID id) {
        var window = windows.remove(id);
        if (window != null) views.close(id, window.session());
        var map = mapWindows.remove(id);
        if (map != null) views.close(id, map.session());
    }

    private void openMap(Player player, boolean styled) {
        UUID id = player.getUniqueId();
        var document = DemoViews.map(styled, "");
        if (!bridge.uis().capabilities(id).filter(c -> c.supports(document)).isPresent()) {
            player.sendMessage("The workshop map requires ExpertBridge UI schema 40.");
            return;
        }
        closeWindow(id);
        try {
            mapWindows.put(id, new MapWindow(views.open(id, document), styled));
        } catch (IllegalStateException unavailable) {
            player.sendMessage("Close the current Bridge window before opening the map.");
        }
    }

    private void openStyledMap(Player player, UUID request, int attempt) {
        UUID id = player.getUniqueId();
        if (!request.equals(mapRequests.get(id))) return;
        if (!player.isOnline() || !bridge.uis().supported(id)) {
            mapRequests.remove(id);
            return;
        }
        var status = styleProvider == null ? null : styleProvider.prepare(id, DemoViews.STYLE);
        if (status != null && status.stage() == ResourceProfiles.Stage.READY) {
            mapRequests.remove(id);
            openMap(player, true);
            return;
        }
        if (status == null || status.stage() == ResourceProfiles.Stage.FALLBACK || attempt >= 120) {
            player.sendMessage("The styled map pack is unavailable. Opening the standard map.");
            mapRequests.remove(id);
            openMap(player, false);
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, () -> openStyledMap(player, request, attempt + 1), 5);
    }

    private void playScene(Player player) {
        if (scenes == null) return;
        var point = player.getLocation().add(player.getLocation().getDirection().multiply(4));
        var audience = player.getWorld().getPlayers().stream()
                .filter(p -> p.getLocation().distanceSquared(player.getLocation()) <= 24 * 24)
                .map(Player::getUniqueId).limit(Cinematics.MAX_AUDIENCE).collect(java.util.stream.Collectors.toSet());
        var program = new Cinematics.Program(player.getWorld().getKey().toString(), 65, true, List.of(
                new Cinematics.Caption(0, 65, "Survey relay online", 0xf0dda0, 22, Cinematics.Transition.SLIDE_UP),
                new Cinematics.Screen(0, 24, 0x00182036, 0x50182036, Cinematics.Transition.FADE),
                new Cinematics.Audio(8, 24, "minecraft:block.note_block.chime",
                        Cinematics.Channel.SOUND, .6f, 1, false),
                new Cinematics.Particles(4, 45, new Visuals.Vec(point.getX(), point.getY(), point.getZ()),
                        Cinematics.ParticleShape.SPIRAL, 0xf0dda0, 1.6f, 2, 1, 10, 4)));
        scenes.play(program, audience, 12);
    }

    private void action(Uis.Action action) {
        var player = Bukkit.getPlayer(action.player());
        if (player == null || !views.current(action.player(), action.session(), action.revision())) return;
        if (action.template().equals(DemoViews.MAP)) {
            var map = mapWindows.get(action.player());
            if (map != null)
                views.update(action.player(), action.session(), DemoViews.map(map.styled(), action.value()));
        } else if (action.template().equals(DemoViews.STATION)) {
            stationAction(player, action);
        } else if (action.template().equals(DemoViews.SLOTS)) {
            cursorAction(player, action);
        }
    }

    private void stationAction(Player player, Uis.Action event) {
        var snapshot = stationSnapshot(player);
        if (snapshot == null) return;
        var old = snapshot.state();
        var next = old;
        String message;
        switch (event.key()) {
            case "recipe" -> {
                if (old.working()) return;
                int recipe = Integer.parseInt(event.value());
                next = old.select(recipe);
                station.select(player, next);
                message = "Selected " + next.selected().label;
            }
            case "amount" -> {
                if (old.working()) return;
                int amount = (int) Double.parseDouble(event.value());
                next = old.amount(amount);
                station.select(player, next);
                message = "Batch size · " + amount;
            }
            case "produce" -> {
                message = old.refusal();
                if (message.isEmpty()) {
                    var started = old.start(now());
                    var result = station.apply(player, snapshot, started);
                    if (result == Result.APPLIED) {
                        next = started;
                        pending.add(event.player());
                        message = "Batch started";
                    } else message = "Could not start batch (" + result + ")";
                }
            }
            case "load_copper", "load_quartz" -> {
                boolean copper = event.key().equals("load_copper");
                int count = copper ? old.copper() : old.quartz();
                int moved = station.load(player, copper, Math.min(16, StationState.CAPACITY - count));
                next = old.slot(copper ? "copper" : "quartz", count + moved);
                message = moved > 0 ? "Loaded " + moved + " items"
                        : count >= StationState.CAPACITY ? "Input is full" : "No matching items in your inventory";
            }
            case "collect" -> {
                int moved = station.collect(player, old);
                next = old.slot("output", old.output() - moved);
                message = moved > 0 ? "Collected " + moved + " items"
                        : old.output() == 0 ? "No finished items" : "Your inventory is full";
            }
            default -> { return; }
        }
        if (!views.update(event.player(), event.session(), DemoViews.station(next, now(), message))) return;
        windows.put(event.player(), new Window(event.session(), message));
        updateSlotGrant(player, next);
        updateHud(player, next);
    }

    private void cursorAction(Player player, Uis.Action event) {
        if (!slots.contains(event.player()) || station == null) return;
        if (station.click(player, event.key(), event.value().equals("R")) != Result.APPLIED) return;
        var snapshot = stationSnapshot(player);
        if (snapshot == null) return;
        if (views.update(event.player(), event.session(), DemoViews.slots(snapshot.state())))
            updateHud(player, snapshot.state());
    }

    private static long now() { return System.currentTimeMillis(); }

    private StationInventory.Snapshot stationSnapshot(Player player) {
        var snapshot = station == null ? null : station.read(player);
        if (snapshot == null) player.sendMessage("The fabrication bench storage is unavailable.");
        else if (snapshot.state().working()) pending.add(player.getUniqueId());
        return snapshot;
    }

    private void tick() {
        if (world != null) world.tick();
        if (pending.isEmpty() && dirtyHud.isEmpty()) return;
        var watched = new HashSet<>(pending);
        watched.addAll(dirtyHud);
        for (var id : watched) {
            var player = Bukkit.getPlayer(id);
            if (player == null) continue;
            var snapshot = station.read(player);
            if (snapshot == null) {
                pending.remove(id);
                dirtyHud.remove(id);
                continue;
            }
            var old = snapshot.state();
            var next = old.finish(now());
            boolean completed = next != old && station.apply(player, snapshot, next) == Result.APPLIED;
            if (completed) {
                pending.remove(id);
                updateSlotGrant(player, next);
            } else next = old;
            if (!completed && !next.working()) {
                pending.remove(id);
                if (dirtyHud.contains(id)) updateHud(player, next);
                continue;
            }
            var w = windows.get(id);
            if (w != null) {
                String message = completed ? "Batch complete" : w.feedback();
                views.updateLive(id, w.session(), DemoViews.station(next, now(), message));
                windows.put(id, new Window(w.session(), message));
            }
            updateHud(player, next);
        }
    }

    private void updateSlotGrant(Player player, StationState state) {
        if (slots.contains(player.getUniqueId())) views.inventory(player.getUniqueId(), DemoViews.slots(state));
    }

    private void updateHud(Player player, StationState state) {
        UUID id = player.getUniqueId();
        if (!huds.contains(id)) return;
        boolean accepted = views.hud(id, DemoViews.hud(state, now()));
        accepted &= signals.hud(id, DemoViews.signal(state));
        if (accepted) dirtyHud.remove(id);
        else dirtyHud.add(id);
    }

    private static byte[] styleArchive() {
        try {
            var png = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                boolean edge = x == 0 || y == 0 || x == 15 || y == 15;
                png.setRGB(x, y, edge ? 0xff48465c : 0xff1b1a25);
            }
            var bytes = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(bytes)) {
                var entry = new ZipEntry("assets/" + DemoViews.STYLE_NS + "/textures/gui/map_panel.png");
                entry.setTime(0);
                zip.putNextEntry(entry);
                ImageIO.write(png, "PNG", zip);
                zip.closeEntry();
            }
            return bytes.toByteArray();
        } catch (IOException error) { throw new IllegalStateException("Demo style archive", error); }
    }
}
