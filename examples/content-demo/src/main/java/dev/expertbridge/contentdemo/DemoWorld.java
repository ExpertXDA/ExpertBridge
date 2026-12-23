package dev.expertbridge.contentdemo;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Blueprints;
import dev.expertbridge.api.Cinematics;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.CustomItems;
import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.NativeModelPack;
import dev.expertbridge.api.NetworkVisuals;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.paper.PaperContent;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Husk;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** One server-owned relay exhibit, including physical content and per-viewer projections. */
final class DemoWorld implements AutoCloseable {
    private static final ActionId PACK = id("world_pack"), RELAY = id("relay"), CHANNEL = id("channel");
    private static final ActionId PROBE = id("conduit_probe"), SUIT = id("conduit_suit"), ARMOR = id("armor_geometry");
    private static final ActionId SENTINEL = id("sentinel"), SENTINEL_ASSET = id("sentinel_body");
    private static final ActionId PLAN = id("relay_plan"), NETWORK = id("relay_network"), BOLT = id("relay_bolt");
    private static final Blueprints.Offset FOOT = new Blueprints.Offset(0, 0, 0);
    private static final Blueprints.Offset INLET = new Blueprints.Offset(1, 0, 0);
    private static final Blueprints.Offset COIL = new Blueprints.Offset(0, 1, 0);
    private static final Blueprints.Offset OUTLET = new Blueprints.Offset(0, 2, 0);
    private static final Map<Blueprints.Offset, Blueprints.Status> INITIAL_PLAN = Map.of(
            FOOT, Blueprints.Status.CORRECT, INLET, Blueprints.Status.MISSING,
            COIL, Blueprints.Status.INCORRECT, OUTLET, Blueprints.Status.MISSING);

    private final ContentDemo plugin;
    private final ExpertBridgeApi bridge;
    private final Cinematics.Owner scenes;
    private final CustomBlocks blockService;
    private final CustomBlocks.Owner blocks;
    private final CustomItems.Owner items;
    private final CustomMobs.Owner mobs;
    private final Blueprints.Owner plans;
    private final NamespacedKey kitToken;
    private NetworkVisuals.Network network;
    private Exhibit open;

    DemoWorld(ContentDemo plugin, ExpertBridgeApi bridge, Cinematics.Owner scenes) {
        this.plugin = plugin;
        this.bridge = bridge;
        this.scenes = scenes;
        blockService = service(CustomBlocks.class);
        blocks = blockService.owner(plugin.getName());
        items = service(CustomItems.class).owner(plugin.getName());
        mobs = service(CustomMobs.class).owner(plugin.getName());
        plans = service(Blueprints.class).owner(plugin.getName());
        kitToken = new NamespacedKey(plugin, "world_kit");
    }

    void register() throws IOException {
        byte[] zip = DemoPack.archive();
        var archive = plugin.getDataFolder().toPath().resolve("world-models.zip");
        Files.createDirectories(archive.getParent());
        Files.write(archive, zip);
        var pack = NativeModelPack.inspect(PACK, 1, zip);
        items.registerPack(pack);
        var visuals = bridge.visuals();
        visuals.register(new Visuals.Asset(ARMOR, List.of(
                DemoWorldModels.part("trim_l", "minecraft:cut_copper", -.43, 1.41, -.02, .26, .17, .41),
                DemoWorldModels.part("trim_r", "minecraft:cut_copper", .43, 1.41, -.02, .26, .17, .41))));
        items.register(new CustomItems.Definition(PROBE, 1, new ActionId("minecraft:blaze_rod"),
                Optional.of(id("relay_probe")), Optional.empty(), "Conduit probe", 128, 24));
        items.register(new CustomItems.Definition(SUIT, 1, new ActionId("minecraft:iron_chestplate"),
                Optional.of(id("relay_suit")), Optional.of(new CustomItems.Armor(
                        CustomItems.ArmorSlot.CHEST, id("relay_suit"), Optional.of(ARMOR))), "Relay jacket", 0, 0));
        registerBlocks();
        DemoWorldModels.registerMob(visuals, mobs, SENTINEL_ASSET, SENTINEL);
    }

    private void registerBlocks() {
        var orbit = new CustomBlocks.Animation(List.of(
                new Visuals.Keyframe(0, DemoWorldModels.pose(0, .04, 0, 1)),
                new Visuals.Keyframe(700, DemoWorldModels.pose(0, .16, 0, 1.06)),
                new Visuals.Keyframe(1400, DemoWorldModels.pose(0, .04, 0, 1))), true);
        var behavior = new CustomBlocks.Behavior(List.of(), Map.of(
                CustomBlocks.SoundAction.PLACE, sound("block.copper.place"),
                CustomBlocks.SoundAction.USE, sound("block.amethyst_block.chime"),
                CustomBlocks.SoundAction.BREAK, sound("block.copper.break")));
        blocks.register(new CustomBlocks.Definition(RELAY, 1, "idle",
                Map.of("idle", "minecraft:smooth_stone", "live", "minecraft:smooth_stone"),
                Map.of("idle", new CustomBlocks.Model(id("relay_idle"), Visuals.Transform.IDENTITY, true),
                        "live", new CustomBlocks.Model(id("relay_live"), Visuals.Transform.IDENTITY, true, Optional.of(orbit))),
                Map.of("powered", new CustomBlocks.Flag(false)), Optional.empty(), behavior,
                Optional.of(new CustomBlocks.Description("Survey relay", "Physical relay with an animated powered state"))),
                event -> true, cell -> ((CustomBlocks.Flag) cell.properties().get("powered")).value() ? "live" : "idle",
                new CustomBlocks.Lifecycle() {
                    @Override public void observed(CustomBlocks.BlockEvent event) {
                        if (open == null || event.kind() != CustomBlocks.EventKind.INTERACT
                                || !open.owner.equals(event.actor().orElse(null)) || !event.block().position().equals(open.relay())
                                || event.hit().filter(hit -> hit.hand() == CustomBlocks.Hand.MAIN).isEmpty()) return;
                        toggleRelay();
                    }
                });
        var carriers = new LinkedHashMap<String, String>();
        var models = new LinkedHashMap<String, CustomBlocks.Model>();
        for (String state : List.of("terminal", "east_west", "west_south", "north_south")) {
            carriers.put(state, "minecraft:glass");
            models.put(state, new CustomBlocks.Model(id("channel_" + state), Visuals.Transform.IDENTITY, false));
        }
        blocks.register(new CustomBlocks.Definition(CHANNEL, 1, "terminal", carriers, models, Map.of()), event -> true);
    }

    boolean command(Player player, String action) {
        switch (action) {
            case "world" -> start(player);
            case "pack" -> offer(player);
            case "kit" -> kit(player);
            case "charge" -> charge(player);
            case "relay", "flow", "blueprint", "salute", "cast" -> {
                if (!owns(player)) {
                    player.sendMessage("Open your relay exhibit in this world first.");
                    return true;
                }
                switch (action) {
                    case "relay" -> toggleRelay();
                    case "flow" -> open.nextFlow();
                    case "blueprint" -> open.nextBlueprint();
                    case "salute" -> open.sentinels.forEach(mob -> mob.play("salute", 1));
                    case "cast" -> open.cast();
                    default -> throw new AssertionError(action);
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private boolean owns(Player player) {
        return open != null && open.owner.equals(player.getUniqueId()) && open.anchor.getWorld().equals(player.getWorld());
    }

    private void start(Player player) {
        if (open != null) {
            player.sendMessage("The relay exhibit is already open. Close it before starting another.");
            return;
        }
        if (!bridge.worldVisuals().ready(player.getUniqueId())) {
            player.sendMessage("Wait for the ExpertBridge world renderer.");
            return;
        }
        var feet = player.getLocation();
        var anchor = new Location(feet.getWorld(), feet.getBlockX() - 3, feet.getBlockY(), feet.getBlockZ() + 4);
        var exhibit = new Exhibit(player, anchor);
        if (!exhibit.spaceFree()) {
            player.sendMessage("The exhibit needs clear, loaded space ahead (11 blocks wide and 9 deep). It builds toward +Z.");
            return;
        }
        try {
            if (network == null) registerProjections(anchor);
            open = exhibit;
            exhibit.place();
            offer(player);
            player.sendMessage("Relay exhibit open. Use kit, charge, relay, flow, blueprint, salute or cast.");
        } catch (RuntimeException error) {
            close(player.getUniqueId());
            plugin.getLogger().warning("Relay exhibit could not open: " + error.getMessage());
            player.sendMessage("Could not open the relay exhibit.");
        }
    }

    private void registerProjections(Location sample) {
        plans.register(new Blueprints.Definition(PLAN, 1, INITIAL_PLAN.keySet(), Set.of(
                new Blueprints.Port(INLET, Blueprints.Face.NORTH, Blueprints.PortKind.INPUT),
                new Blueprints.Port(OUTLET, Blueprints.Face.EAST, Blueprints.PortKind.OUTPUT)),
                Map.of(Blueprints.Status.CORRECT, block(sample, Material.WAXED_OXIDIZED_CUT_COPPER),
                        Blueprints.Status.MISSING, block(sample, Material.LIGHT_BLUE_STAINED_GLASS),
                        Blueprints.Status.INCORRECT, block(sample, Material.ORANGE_STAINED_GLASS)),
                Map.of(Blueprints.PortKind.INPUT, item(sample, Material.PRISMARINE_CRYSTALS),
                        Blueprints.PortKind.OUTPUT, item(sample, Material.COPPER_INGOT))));
        var colors = new EnumMap<NetworkVisuals.Flow, List<WorldVisuals.DisplayTemplate>>(NetworkVisuals.Flow.class);
        colors.put(NetworkVisuals.Flow.UNPOWERED, List.of(block(sample, Material.GRAY_CONCRETE)));
        colors.put(NetworkVisuals.Flow.WAITING, List.of(block(sample, Material.YELLOW_CONCRETE)));
        colors.put(NetworkVisuals.Flow.FORWARD, List.of(block(sample, Material.SEA_LANTERN)));
        colors.put(NetworkVisuals.Flow.REVERSE, List.of(block(sample, Material.BLUE_CONCRETE)));
        colors.put(NetworkVisuals.Flow.OVERLOADED, List.of(block(sample, Material.RED_CONCRETE)));
        var style = new NetworkVisuals.Style(colors, List.of(item(sample, Material.COPPER_INGOT)));
        if (!bridge.worldVisuals().register(DemoWorldModels.bolt(BOLT, item(sample, Material.PRISMARINE_CRYSTALS))))
            throw new IllegalStateException("Could not register the projection program");
        try {
            network = service(NetworkVisuals.class).create(plugin.getName(), NETWORK, 1, style);
        } catch (RuntimeException error) {
            bridge.worldVisuals().unregister(BOLT);
            throw error;
        }
    }

    private void offer(Player player) {
        String url = plugin.getConfig().getString("native-pack-url", "").trim();
        if (items.packReady(player.getUniqueId(), PACK) || url.isEmpty()) return;
        try {
            if (!items.offerPack(player.getUniqueId(), PACK, URI.create(url)))
                player.sendMessage("The client could not receive the relay model pack.");
        } catch (IllegalArgumentException invalid) {
            player.sendMessage("The relay model pack URL is invalid.");
        }
    }

    private void kit(Player player) {
        if (!owns(player)) {
            player.sendMessage("Open the exhibit before requesting the kit.");
            return;
        }
        if (open.equipment != null) {
            player.sendMessage("This exhibit has already issued a kit.");
            return;
        }
        long empty = java.util.Arrays.stream(player.getInventory().getStorageContents())
                .filter(stack -> stack == null || stack.getType().isAir()).count();
        if (empty < 2) {
            player.sendMessage("The relay kit needs two free inventory slots.");
            return;
        }
        open.equipment = items.trackEquipment(player.getUniqueId());
        player.getInventory().addItem(kitItem(PROBE, probeState(false)),
                kitItem(SUIT, new CustomItems.State(.4, 0x7cead5, false, List.of())));
        player.sendMessage("Conduit probe and relay jacket issued. Equip the jacket and hold the probe to charge it.");
    }

    private ItemStack kitItem(ActionId id, CustomItems.State state) {
        var stack = PaperContent.decodeItem(items.create(id, 1, state));
        var meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(kitToken, PersistentDataType.STRING, open.token);
        stack.setItemMeta(meta);
        return stack;
    }

    private void charge(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!owns(player) || held.getType().isAir() || player.hasCooldown(held)) return;
        var encoded = PaperContent.encodeItem(held);
        items.inspect(encoded).filter(marker -> marker.definition().equals(PROBE)).ifPresent(marker -> {
            var updated = items.update(encoded, marker.revision(),
                    probeState(!Boolean.TRUE.equals(held.getItemMeta().getEnchantmentGlintOverride())));
            updated.ifPresent(stack -> {
                player.getInventory().setItemInMainHand(PaperContent.decodeItem(stack));
                items.startCooldown(player.getUniqueId(), stack);
            });
        });
    }

    private void toggleRelay() {
        blockService.block(open.relay()).ifPresent(cell -> {
            boolean live = !cell.state().equals("live");
            blocks.update(cell.position(), cell.revision(), Map.of("powered", new CustomBlocks.Flag(live)))
                    .ifPresent(updated -> open.showFlow(live ? NetworkVisuals.Flow.FORWARD : NetworkVisuals.Flow.UNPOWERED));
        });
    }

    void tick() {
        if (open == null) return;
        var player = Bukkit.getPlayer(open.owner);
        if (player == null || !owns(player) || player.getLocation().distanceSquared(open.anchor) > 48 * 48) {
            close(open.owner);
            return;
        }
        if (open.networkView == null && open.prepareAttempts++ < 40) open.prepare();
        if (open.networkView != null && !open.routeIntact()) open.stopRoute();
    }

    void close(UUID viewer) {
        if (open == null || !open.owner.equals(viewer)) return;
        Exhibit exhibit = open;
        open = null;
        exhibit.close();
    }

    @Override public void close() {
        if (open != null) close(open.owner);
        if (network != null) {
            network.close();
            bridge.worldVisuals().unregister(BOLT);
        }
        plans.close();
        mobs.close();
        bridge.visuals().unregister(SENTINEL_ASSET);
        bridge.visuals().unregister(ARMOR);
        blocks.close();
        items.close();
    }

    private final class Exhibit {
        final UUID owner;
        final String token = UUID.randomUUID().toString();
        final Location anchor;
        final List<CustomBlocks.Position> placed = new ArrayList<>();
        final List<CustomMobs.Mob> sentinels = new ArrayList<>();
        final Set<Chunk> pinned = new java.util.HashSet<>();
        final UUID edge = UUID.randomUUID(), cargo = UUID.randomUUID();
        final Map<CustomBlocks.Position, String> path = new LinkedHashMap<>();
        Blueprints.View blueprint;
        NetworkVisuals.View networkView;
        CustomItems.EquipmentBinding equipment;
        Cinematics.Run casting;
        NetworkVisuals.Flow flow = NetworkVisuals.Flow.UNPOWERED;
        int blueprintStep, prepareAttempts;
        boolean routeVisible;

        Exhibit(Player player, Location at) {
            owner = player.getUniqueId();
            anchor = at;
            for (int x = 1; x <= 5; x++) path.put(pos(x, 0, 0), x == 5 ? "west_south" : "east_west");
            for (int z = 1; z <= 4; z++) path.put(pos(5, 0, z), z == 4 ? "terminal" : "north_south");
        }

        boolean spaceFree() {
            var world = anchor.getWorld();
            if (anchor.getBlockY() < world.getMinHeight() || anchor.getBlockY() > world.getMaxHeight() - 5) return false;
            for (int x = 0; x <= 10; x++) {
                for (int z = 0; z <= 8; z++) {
                    Location point = anchor.clone().add(x, 0, z);
                    if (!world.isChunkLoaded(point.getBlockX() >> 4, point.getBlockZ() >> 4)) return false;
                    for (int y = 0; y <= 3; y++) {
                        if (!world.getBlockAt(point.getBlockX(), point.getBlockY() + y, point.getBlockZ()).isEmpty())
                            return false;
                    }
                }
            }
            return true;
        }

        void place() {
            placeBlock(relay(), RELAY);
            for (var entry : path.entrySet()) {
                var placed = placeBlock(entry.getKey(), CHANNEL);
                blocks.setState(placed.position(), placed.revision(), entry.getValue()).orElseThrow();
            }
            int x = 1;
            for (String variant : List.of("mini", "standard", "elite")) {
                var at = anchor.clone().add(x + .5, 0, 6.5);
                pin(at.getBlockX(), at.getBlockZ());
                var actor = anchor.getWorld().spawn(at, Husk.class, zombie -> {
                    zombie.setAdult();
                    zombie.setAI(false);
                    zombie.setGravity(false);
                    zombie.setSilent(true);
                    zombie.setInvulnerable(true);
                    zombie.setPersistent(false);
                    zombie.setRotation(180, 0);
                });
                var bound = mobs.bind(actor.getUniqueId(), SENTINEL, variant);
                if (bound.isEmpty()) {
                    actor.remove();
                    throw new IllegalStateException("Could not bind the " + variant + " sentinel");
                }
                sentinels.add(bound.orElseThrow());
                x += 2;
            }
        }

        CustomBlocks.Instance placeBlock(CustomBlocks.Position position, ActionId type) {
            pin(position.x(), position.z());
            var result = blocks.place(position, type).orElseThrow();
            placed.add(position);
            return result;
        }

        void pin(int x, int z) {
            var chunk = anchor.getWorld().getChunkAt(x >> 4, z >> 4);
            if (pinned.add(chunk)) chunk.addPluginChunkTicket(plugin);
        }

        void prepare() {
            var dimension = dimension();
            bridge.worldVisuals().prepare(owner, BOLT);
            network.prepare(owner);
            if (!network.ready(owner, dimension)) return;
            networkView = network.open(owner, dimension).orElse(null);
            if (networkView != null) {
                showFlow(flow);
                blueprint = plans.open(owner, PLAN, planAt(Blueprints.Rotation.NORTH, OptionalInt.empty()), INITIAL_PLAN, 9)
                        .orElse(null);
            }
        }

        void showFlow(NetworkVisuals.Flow next) {
            flow = next;
            if (networkView == null) return;
            if (!routeIntact()) {
                stopRoute();
                return;
            }
            var source = vec(1.5, .47, .5);
            var corner = vec(5.5, .47, .5);
            var exit = vec(5.5, .47, 4.5);
            boolean reversed = next == NetworkVisuals.Flow.REVERSE;
            double speed = next == NetworkVisuals.Flow.OVERLOADED ? 5 : next == NetworkVisuals.Flow.FORWARD || reversed ? 2 : 0;
            var route = reversed ? List.of(exit, corner, source) : List.of(source, corner, exit);
            routeVisible = networkView.energyGroup(edge, List.of(energy(source, corner), energy(corner, exit)));
            if (routeVisible) networkView.cargo(cargo, new NetworkVisuals.Cargo(0, route, 0, speed, Map.of(1, 18)));
        }

        boolean routeIntact() {
            return path.keySet().stream().allMatch(position ->
                    blockService.block(position).filter(cell -> cell.type().equals(CHANNEL)).isPresent());
        }

        void stopRoute() {
            if (!routeVisible) return;
            networkView.remove(edge);
            networkView.remove(cargo);
            routeVisible = false;
        }

        private NetworkVisuals.Energy energy(Visuals.Vec from, Visuals.Vec to) {
            var a = new Visuals.Vec(from.x(), from.y() + .36, from.z());
            var b = new Visuals.Vec(to.x(), to.y() + .36, to.z());
            return new NetworkVisuals.Energy(a, b, flow, 0, flow == NetworkVisuals.Flow.UNPOWERED ? .25 : .85, 1.2);
        }

        void nextFlow() {
            var values = NetworkVisuals.Flow.values();
            showFlow(values[(flow.ordinal() + 1) % values.length]);
        }

        void nextBlueprint() {
            if (blueprint == null) return;
            blueprintStep = (blueprintStep + 1) % 4;
            switch (blueprintStep) {
                case 1 -> blueprint.place(blueprint.revision(), planAt(Blueprints.Rotation.EAST, OptionalInt.empty()));
                case 2 -> blueprint.place(blueprint.revision(), planAt(Blueprints.Rotation.EAST, OptionalInt.of(1)));
                case 3 -> blueprint.update(blueprint.revision(), Map.of(COIL, Blueprints.Status.CORRECT));
                default -> {
                    blueprint.place(blueprint.revision(), planAt(Blueprints.Rotation.NORTH, OptionalInt.empty()));
                    blueprint.update(blueprint.revision(), INITIAL_PLAN);
                }
            }
        }

        void cast() {
            if (scenes == null || casting != null && casting.active()) return;
            var warning = new Cinematics.Particles(0, 34, vec(8.5, .1, 5.5),
                    Cinematics.ParticleShape.RING, 0xe9a64e, 1.7f, 0, .7f, 20, 2);
            var flash = new Cinematics.Particles(35, 18, vec(8.5, .45, 5.5),
                    Cinematics.ParticleShape.COLUMN, 0x76ebdb, .45f, 2.4f, .8f, 11, 2);
            var cue = new Cinematics.Audio(32, 18, "minecraft:block.amethyst_block.chime",
                    Cinematics.Channel.SOUND, .8f, .8f, false);
            var track = new Cinematics.Track(11, 24, view -> {
                var renderer = bridge.worldVisuals();
                UUID instance = UUID.randomUUID();
                var state = new WorldVisuals.State(instance, 1, BOLT, dimension(), vec(1.5, .9, 5.5),
                        Visuals.Rotation.IDENTITY, view.elapsedTicks() * 50L, 1,
                        WorldVisuals.Clock.SERVER_TICKS, 0, List.of(), 2500);
                if (!renderer.state(view.viewer(), state)) return () -> {};
                return () -> renderer.stop(view.viewer(), instance);
            });
            casting = scenes.play(new Cinematics.Program(dimension(), 54, false,
                    List.of(warning, flash, cue), List.of(track), List.of()), Set.of(owner), 8);
        }

        Blueprints.Placement planAt(Blueprints.Rotation rotation, OptionalInt layer) {
            return new Blueprints.Placement(dimension(), anchor.getBlockX() + 8, anchor.getBlockY(),
                    anchor.getBlockZ() + 1, rotation, layer);
        }

        String dimension() { return anchor.getWorld().getKey().toString(); }
        CustomBlocks.Position relay() { return pos(0, 0, 0); }
        CustomBlocks.Position pos(int x, int y, int z) {
            return new CustomBlocks.Position(anchor.getWorld().getUID(),
                    anchor.getBlockX() + x, anchor.getBlockY() + y, anchor.getBlockZ() + z);
        }
        Visuals.Vec vec(double x, double y, double z) {
            return new Visuals.Vec(anchor.getX() + x, anchor.getY() + y, anchor.getZ() + z);
        }

        void close() {
            if (casting != null) casting.close();
            if (networkView != null) networkView.close();
            if (blueprint != null) blueprint.close();
            if (equipment != null) {
                equipment.close();
                var viewer = Bukkit.getPlayer(owner);
                if (viewer != null) {
                    var inventory = viewer.getInventory();
                    var contents = inventory.getContents();
                    for (int i = 0; i < contents.length; i++) {
                        if (isKit(contents[i])) inventory.clear(i);
                    }
                    if (isKit(viewer.getItemOnCursor())) viewer.setItemOnCursor(null);
                }
            }
            for (var sentinel : sentinels) {
                var actor = Bukkit.getEntity(sentinel.entityId());
                sentinel.close();
                if (actor != null) actor.remove();
            }
            for (var position : placed) {
                blockService.block(position).filter(cell -> cell.type().equals(RELAY) || cell.type().equals(CHANNEL))
                        .ifPresent(cell -> blocks.remove(position, cell.revision()));
            }
            for (var chunk : pinned) chunk.removePluginChunkTicket(plugin);
        }

        boolean isKit(ItemStack item) {
            return item != null && item.hasItemMeta()
                    && token.equals(item.getItemMeta().getPersistentDataContainer().get(kitToken, PersistentDataType.STRING));
        }
    }

    private static WorldVisuals.DisplayTemplate block(Location at, Material material) {
        var sprite = at.getWorld().createEntity(at, BlockDisplay.class);
        sprite.setBlock(material.createBlockData());
        sprite.setBrightness(new Display.Brightness(15, 15));
        return PaperContent.displayTemplate(sprite);
    }

    private static WorldVisuals.DisplayTemplate item(Location at, Material material) {
        var sprite = at.getWorld().createEntity(at, ItemDisplay.class);
        sprite.setItemStack(new ItemStack(material));
        sprite.setBrightness(new Display.Brightness(15, 15));
        return PaperContent.displayTemplate(sprite);
    }

    private static <T> T service(Class<T> type) {
        return Optional.ofNullable(Bukkit.getServicesManager().load(type))
                .orElseThrow(() -> new IllegalStateException("ExpertBridge service unavailable: " + type.getSimpleName()));
    }

    private static CustomItems.State probeState(boolean live) {
        return new CustomItems.State(live ? .9 : .2, live ? 0x92f0ca : 0xe6bf78, live,
                List.of(new CustomItems.Line(live ? "Charge 90%" : "Charge 20%", live ? 0x92f0ca : 0xe6bf78)));
    }

    private static CustomBlocks.SoundCue sound(String event) {
        return new CustomBlocks.SoundCue(new ActionId("minecraft:" + event), .7f, 1);
    }

    private static ActionId id(String key) { return DemoViews.id(key); }
}
