package dev.expertbridge.animationexample;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

public final class AnimationExample extends JavaPlugin implements org.bukkit.event.Listener {
    private static final ActionId WAVE = new ActionId("expertbridgeanimationexample:wave");
    private static final ActionId TAIL = new ActionId("expertbridgeanimationexample:tail");
    private static final ActionId PREVIEW = new ActionId("expertbridgeanimationexample:preview");
    private static final ActionId MARKERS = new ActionId("expertbridgeanimationexample:markers");
    private static final ActionId MODEL = new ActionId("expertbridgeanimationexample:model");
    private static final ActionId HIDE_TAIL =
            new ActionId("expertbridgeanimationexample:hide_tail");
    private static final ActionId LOAD_RIG = new ActionId("expertbridgeanimationexample:load_rig");
    private static final Layer LAYER = Layer.additive("demo");
    private static final Set<Channel> TRS =
            Set.of(Channel.TRANSLATION, Channel.ROTATION, Channel.SCALE);
    private static final Transform EMPTY = new Transform(null, null, null, null, null);
    private final List<Animations.Target> actors = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private final List<Session> sessions = new ArrayList<>();
    private final Map<UUID, Binding> fakeBindings = new HashMap<>();
    private final Map<UUID, Binding> modelBindings = new HashMap<>();
    private final Map<UUID, Map<UUID, Binding>> loadModels = new HashMap<>();
    private final Map<UUID, Preview> previews = new HashMap<>();
    private final UUID modelId = UUID.randomUUID();
    private long modelGeneration;
    private Owner owner;
    private Animations service;
    private Visuals visuals;
    private Rig modelRig;
    private Rig loadRig;
    private BukkitTask publisher;
    private PacketMannequin packets;
    private Location fakeLocation;
    private final Set<UUID> sceneConsent = new HashSet<>();
    private Uis.Owner ui;
    private Scene scene;
    private final double[] tickMillis = new double[512];
    private int tickIndex, tickCount;
    private boolean loadMode;

    private record Preview(UUID viewer, Animations.Target actor) {}

    @Override
    public void onEnable() {
        var api = Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));
        if (!api.hasAnimations()) {
            getLogger().warning("This example requires the standalone Paper animation adapter");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        service = api.animations();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (Boolean.getBoolean("expertbridge.lab")) installTickSampler();
        visuals = api.visuals();
        owner = service.owner(getName());
        if (Boolean.getBoolean("expertbridge.lab"))
            owner.onLifecycle(
                    event -> {
                        if (event instanceof SceneEvent sceneEvent)
                            getLogger().info("ANIM_DEMO_SCENE " + sceneEvent);
                    });
        if (api.hasUis()) {
            ui = api.uis().register(getName().toLowerCase(Locale.ROOT));
            ui.onReady(
                    event -> {
                        var preview = previews.get(event.session());
                        if (preview == null || event.revision() != 1) return;
                        getLogger().info("ANIM_PREVIEW_READY " + event.player());
                    });
            ui.onClose(
                    event -> {
                        var preview = previews.remove(event.session());
                        if (preview != null) preview.actor.close();
                    });
        }
        var root = new Bone("base", null, EMPTY, TRS);
        var tailBind = new Transform(new Animations.Vector(0, 0, -.32f), null, null, null, null);
        var tail =
                new Bone(
                        "tail",
                        "base",
                        tailBind,
                        Set.of(
                                Channel.TRANSLATION,
                                Channel.ROTATION,
                                Channel.SCALE,
                                Channel.VISIBILITY));
        modelRig = owner.registerRig(new Rig(MODEL, 1, List.of(root, tail)));
        if (!getDataFolder().toPath().resolve("animations/wave.properties").toFile().exists())
            saveResource("animations/wave.properties", false);
        owner.registerClip(loadWave());
        owner.registerClip(
                new Clip(
                        PREVIEW,
                        Animations.HUMANOID,
                        500,
                        List.of(
                                new Track(
                                        "right_arm",
                                        Interpolation.STEP,
                                        List.of(new Key(0, arm(1.65f, 1.02f)))),
                                new Track(
                                        "head",
                                        Interpolation.STEP,
                                        List.of(new Key(0, rotation(0, 1, 0, .42f)))))));
        owner.registerClip(
                new Clip(
                        MARKERS,
                        Animations.HUMANOID,
                        1800,
                        List.of(
                                new Track(
                                        "right_arm",
                                        Interpolation.SMOOTH,
                                        List.of(
                                                new Key(0, arm(.3f, .1f)),
                                                new Key(700, arm(1.4f, .7f)),
                                                new Key(1800, arm(.3f, .1f))))),
                        List.of(
                                new Animations.Marker("spark", 650, MarkerEffect.SPARK),
                                new Animations.Marker("chime", 1000, MarkerEffect.CHIME))));
        registerTail(Animations.WOLF, new ActionId(TAIL.value() + "_wolf"));
        registerTail(modelRig, TAIL);
        owner.registerClip(
                new Clip(
                        HIDE_TAIL,
                        modelRig,
                        500,
                        List.of(
                                new Track(
                                        "tail",
                                        Interpolation.STEP,
                                        List.of(
                                                new Key(
                                                        0,
                                                        new Transform(
                                                                null, null, null, false,
                                                                null)))))));
        var basePart =
                new Visuals.Part(
                        "base",
                        "",
                        Visuals.Bone.INHERIT,
                        Visuals.Kind.MODEL,
                        new Visuals.Transform(
                                new Visuals.Vec(0, .28, 0),
                                Visuals.Rotation.IDENTITY,
                                new Visuals.Vec(.65, .65, .65)),
                        List.of(new Visuals.Model("minecraft:amethyst_block", 1, Visuals.Vec.ZERO)),
                        1,
                        Visuals.View.ALWAYS,
                        0,
                        0);
        var tailPart =
                new Visuals.Part(
                        "tail",
                        "base",
                        Visuals.Bone.INHERIT,
                        Visuals.Kind.MODEL,
                        new Visuals.Transform(
                                new Visuals.Vec(0, 0, -.32),
                                Visuals.Rotation.IDENTITY,
                                new Visuals.Vec(.35, .35, 1)),
                        List.of(
                                new Visuals.Model(
                                        "minecraft:gold_block", 1, new Visuals.Vec(0, 0, -.2))),
                        1,
                        Visuals.View.ALWAYS,
                        0,
                        0);
        visuals.register(new Visuals.Asset(MODEL, List.of(basePart, tailPart)));
        if (Boolean.getBoolean("expertbridge.lab")) registerLoadRig();
    }

    private Clip loadWave() {
        var path = getDataFolder().toPath().resolve("animations/wave.properties");
        var properties = new Properties();
        try (var stream = Files.newInputStream(path)) {
            properties.load(stream);
        } catch (IOException error) {
            throw new IllegalArgumentException("Could not read demo wave asset", error);
        }
        var mapper =
                new AnimationMapping(
                        Animations.HUMANOID,
                        Map.of("source.arm.R", "right_arm", "source.skull", "head"),
                        1d / 16);
        var start = waveArm(properties, "start");
        var peak = waveArm(properties, "peak");
        var settle = waveArm(properties, "settle");
        float yaw = number(properties, "head.yaw");
        var left =
                new AnimationMapping.SourcePose(
                        null, Quaternion.axisAngle(0, 1, 0, -yaw), null, null, null);
        var right =
                new AnimationMapping.SourcePose(
                        null, Quaternion.axisAngle(0, 1, 0, yaw), null, null, null);
        return mapper.clip(
                WAVE,
                1200,
                List.of(
                        new AnimationMapping.SourceTrack(
                                "source.arm.R",
                                Interpolation.SMOOTH,
                                List.of(
                                        new AnimationMapping.SourceKey(0, start),
                                                new AnimationMapping.SourceKey(350, peak),
                                        new AnimationMapping.SourceKey(800, settle),
                                                new AnimationMapping.SourceKey(1200, start))),
                        new AnimationMapping.SourceTrack(
                                "source.skull",
                                Interpolation.LINEAR,
                                List.of(
                                        new AnimationMapping.SourceKey(0, left),
                                        new AnimationMapping.SourceKey(600, right),
                                        new AnimationMapping.SourceKey(1200, left)))),
                List.of());
    }

    private static AnimationMapping.SourcePose waveArm(Properties properties, String key) {
        float pitch = number(properties, key + ".pitch"), bend = number(properties, key + ".bend");
        return new AnimationMapping.SourcePose(
                null, Quaternion.axisAngle(1, 0, 0, pitch), null, null, bend);
    }

    private static float number(Properties properties, String key) {
        String raw = properties.getProperty(key);
        if (raw == null) throw new IllegalArgumentException("Missing demo wave value " + key);
        return Float.parseFloat(raw);
    }

    private void registerLoadRig() {
        var bones = new ArrayList<Bone>();
        var parts = new ArrayList<Visuals.Part>();
        var tracks = new ArrayList<Track>();
        for (int i = 0; i < 14; i++) {
            String bone = "joint_" + i;
            String parent = i == 0 ? null : "joint_0";
            var at =
                    i == 0
                            ? new Visuals.Vec(0, .3, 0)
                            : new Visuals.Vec((i % 4 - 1.5) * .12, i / 4 * .16, 0);
            var bind =
                    new Transform(
                            new Animations.Vector((float) at.x(), (float) at.y(), (float) at.z()),
                            null,
                            null,
                            null,
                            null);
            bones.add(new Bone(bone, parent, bind, TRS));
            parts.add(
                    new Visuals.Part(
                            bone,
                            parent == null ? "" : parent,
                            Visuals.Bone.INHERIT,
                            Visuals.Kind.MODEL,
                            new Visuals.Transform(
                                    at, Visuals.Rotation.IDENTITY, new Visuals.Vec(1, 1, 1)),
                            List.of(
                                    new Visuals.Model(
                                            i % 2 == 0
                                                    ? "minecraft:amethyst_block"
                                                    : "minecraft:gold_block",
                                            .12f,
                                            Visuals.Vec.ZERO)),
                            1,
                            Visuals.View.ALWAYS,
                            0,
                            0));
            tracks.add(
                    new Track(
                            bone,
                            Interpolation.LINEAR,
                            List.of(
                                    new Key(0, rotation(0, 1, 0, -.25f)),
                                    new Key(600, rotation(0, 1, 0, .25f)),
                                    new Key(1200, rotation(0, 1, 0, -.25f)))));
        }
        loadRig = owner.registerRig(new Rig(LOAD_RIG, 1, bones));
        owner.registerClip(new Clip(LOAD_RIG, loadRig, 1200, tracks));
        visuals.register(new Visuals.Asset(LOAD_RIG, parts));
    }

    private void registerTail(Rig rig, ActionId id) {
        owner.registerClip(
                new Clip(
                        id,
                        rig,
                        1000,
                        List.of(
                                new Track(
                                        "tail",
                                        Interpolation.SMOOTH,
                                        List.of(
                                                new Key(0, rotation(0, 1, 0, -.8f)),
                                                new Key(500, rotation(0, 1, 0, .8f)),
                                                new Key(1000, rotation(0, 1, 0, -.8f)))))));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (owner == null || args.length == 0) return false;
        Player viewer =
                args.length > 1
                        ? Bukkit.getPlayerExact(args[1])
                        : sender instanceof Player p ? p : null;
        try {
            switch (args[0]) {
                case "load", "load-rig" ->
                        setupLoad(
                                Objects.requireNonNull(viewer, "Viewer required"),
                                Integer.parseInt(args[2]),
                                args[0].equalsIgnoreCase("load-rig"));
                case "load-metrics" -> metrics(sender);
                case "setup" -> setup(Objects.requireNonNull(viewer, "Viewer required"));
                case "pose" -> pose();
                case "packet-reuse" ->
                        reusePacket(Objects.requireNonNull(viewer, "Viewer required"));
                case "consent" -> {
                    if (!(sender instanceof Player participant)) return false;
                    sceneConsent.add(participant.getUniqueId());
                    sender.sendMessage("ANIM_DEMO_CONSENT " + participant.getName());
                }
                case "pair" ->
                        playerPair(Objects.requireNonNull(viewer, "Viewer required"), args[2]);
                case "clip" -> clip(Clock.REALTIME);
                case "reload" -> owner.replaceClip(loadWave());
                case "ticks" -> clip(Clock.SERVER_TICKS);
                case "hide-tail" -> {
                    stop();
                    var model =
                            actors.stream()
                                    .filter(target -> target.id().equals(modelId))
                                    .findFirst()
                                    .orElseThrow();
                    sessions.add(
                            owner.play(
                                    model,
                                    LAYER,
                                    HIDE_TAIL,
                                    new Playback(Loop.HOLD, 1, 1, 0, false)));
                }
                case "scene" -> scene(Objects.requireNonNull(viewer, "Viewer required"));
                case "mixed" -> mixed(Objects.requireNonNull(viewer, "Viewer required"));
                case "anchor" -> anchored(Objects.requireNonNull(viewer, "Viewer required"));
                case "roots" ->
                        sender.sendMessage(
                                "ANIM_ROOTS "
                                        + spawned.stream()
                                                .map(Entity::getLocation)
                                                .map(
                                                        location ->
                                                                location.getX()
                                                                        + ","
                                                                        + location.getY()
                                                                        + ","
                                                                        + location.getZ())
                                                .toList());
                case "bounds" ->
                        sender.sendMessage(
                                "ANIM_BOUNDS "
                                        + spawned.stream()
                                                .limit(2)
                                                .map(Entity::getBoundingBox)
                                                .map(
                                                        box ->
                                                                String.format(
                                                                        Locale.ROOT,
                                                                        "%.5f,%.5f,%.5f,%.5f,%.5f,%.5f",
                                                                        box.getMinX(),
                                                                        box.getMinY(),
                                                                        box.getMinZ(),
                                                                        box.getMaxX(),
                                                                        box.getMaxY(),
                                                                        box.getMaxZ()))
                                                .toList());
                case "scene-state" ->
                        sender.sendMessage(
                                "ANIM_SCENE " + (scene == null ? "NONE" : scene.state()));
                case "preview" -> preview(Objects.requireNonNull(viewer, "Viewer required"));
                case "preview-pose" ->
                        previewPose(Objects.requireNonNull(viewer, "Viewer required"));
                case "preview-close" ->
                        closePreview(
                                Objects.requireNonNull(viewer, "Viewer required").getUniqueId());
                case "markers" -> markers();
                case "starve" -> {
                    if (publisher != null) {
                        publisher.cancel();
                        publisher = null;
                    }
                }
                case "pause" -> controls(Playing::pause);
                case "resume" -> controls(Playing::resume);
                case "seek" -> controls(play -> play.seek(350));
                case "speed" -> controls(play -> play.speed(2));
                case "stop" -> stop();
                case "clear" -> clear();
                case "status" ->
                        sender.sendMessage(
                                "Animation capability: "
                                        + service.capabilities(
                                                Objects.requireNonNull(viewer, "Viewer required")
                                                        .getUniqueId()));
                default -> {
                    return false;
                }
            }
            sender.sendMessage(
                    "Bridge animation " + args[0] + " OK (" + actors.size() + " targets)");
        } catch (RuntimeException error) {
            sender.sendMessage("Bridge animation failed: " + error.getMessage());
            getLogger().log(java.util.logging.Level.WARNING, "Example command failed", error);
            clear();
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private void installTickSampler() {
        try {
            var type =
                    (Class<? extends org.bukkit.event.Event>)
                            Class.forName(
                                    "com.destroystokyo.paper.event.server.ServerTickEndEvent");
            var duration = type.getMethod("getTickDuration");
            Bukkit.getPluginManager()
                    .registerEvent(
                            type,
                            new org.bukkit.event.Listener() {},
                            org.bukkit.event.EventPriority.MONITOR,
                            (listener, event) -> {
                                try {
                                    tickMillis[tickIndex] = (double) duration.invoke(event);
                                    tickIndex = (tickIndex + 1) % tickMillis.length;
                                    tickCount = Math.min(tickCount + 1, tickMillis.length);
                                } catch (ReflectiveOperationException error) {
                                    throw new org.bukkit.event.EventException(error);
                                }
                            },
                            this);
        } catch (ReflectiveOperationException error) {
            getLogger().warning("Paper tick sampler unavailable: " + error.getMessage());
        }
    }

    private void metrics(CommandSender sender) {
        double[] sorted = Arrays.copyOf(tickMillis, tickCount);
        Arrays.sort(sorted);
        if (sorted.length != 0)
            sender.sendMessage(
                    String.format(
                            Locale.ROOT,
                            "ANIM_TICKS samples=%d p50=%.4f p95=%.4f p99=%.4f",
                            sorted.length,
                            sorted[(int) Math.ceil(sorted.length * .5) - 1],
                            sorted[(int) Math.ceil(sorted.length * .95) - 1],
                            sorted[(int) Math.ceil(sorted.length * .99) - 1]));
        tickCount = tickIndex = 0;
    }

    private void setupLoad(Player viewer, int count, boolean custom) {
        if (!Boolean.getBoolean("expertbridge.lab") || count < 1 || count > 64)
            throw new IllegalArgumentException("Load fixtures require lab mode and 1–64 targets");
        clear();
        loadMode = true;
        var base = viewer.getLocation();
        for (int i = 0; i < count; i++) {
            var at = base.clone().add((i % 8 - 3.5) * .9, 0, 4 + i / 8 * .9);
            if (custom) {
                var id = UUID.randomUUID();
                var dimension = at.getWorld().getKey().toString();
                var instance =
                        new Visuals.Instance(
                                id,
                                1,
                                LOAD_RIG,
                                Visuals.Attachment.world(
                                        dimension,
                                        new Visuals.Vec(at.getX(), at.getY(), at.getZ())),
                                Visuals.Transform.IDENTITY,
                                List.of());
                var bindings = new HashMap<UUID, Binding>();
                for (Player watcher : at.getWorld().getPlayers()) {
                    UUID uuid = watcher.getUniqueId();
                    visuals.put(uuid, instance);
                    bindings.put(uuid, Binding.model(dimension, id, 1));
                }
                loadModels.put(id, bindings);
                actors.add(owner.registerTarget(id, Kind.MODEL, loadRig, provider(bindings)));
                continue;
            }
            var entity =
                    base.getWorld().spawn(at, EntityType.valueOf("MANNEQUIN").getEntityClass());
            entity.setGravity(false);
            entity.setRotation(180, 0);
            spawned.add(entity);
            actors.add(owner.track(entity.getUniqueId()));
        }
    }

    @org.bukkit.event.EventHandler
    public void leave(org.bukkit.event.player.PlayerQuitEvent event) {
        sceneConsent.remove(event.getPlayer().getUniqueId());
    }

    private void setup(Player center) {
        clear();
        var base = center.getLocation();
        var world = base.getWorld();
        var mannequin =
                world.spawn(
                        base.clone().add(-1.6, 0, 5),
                        EntityType.valueOf("MANNEQUIN").getEntityClass());
        mannequin.setGravity(false);
        mannequin.setRotation(180, 0);
        spawned.add(mannequin);
        var zombie =
                world.spawn(
                        base.clone().add(1.6, 0, 5),
                        Zombie.class,
                        e -> {
                            e.setAI(false);
                            e.setAdult();
                            e.setRotation(180, 0);
                            Objects.requireNonNull(e.getEquipment())
                                    .setHelmet(
                                            new org.bukkit.inventory.ItemStack(
                                                    Material.IRON_HELMET));
                        });
        spawned.add(zombie);
        var wolf =
                world.spawn(
                        base.clone().add(2.9, 0, 6),
                        Wolf.class,
                        e -> {
                            e.setAI(false);
                            e.setRotation(205, 0);
                        });
        spawned.add(wolf);
        var playerActor =
                world.getPlayers().stream().filter(p -> p != center).findFirst().orElse(center);
        actors.add(owner.track(playerActor.getUniqueId()));
        for (Entity entity : spawned) actors.add(owner.track(entity.getUniqueId()));

        packets = new PacketMannequin();
        fakeLocation = base.clone().add(0, 0, 5.25);
        int id = 1_400_000_000;
        for (Player viewer : world.getPlayers()) {
            UUID uuid = UUID.randomUUID();
            int entityId = id++;
            packets.spawn(viewer, entityId, uuid, fakeLocation);
            fakeBindings.put(
                    viewer.getUniqueId(), new Binding(world.getKey().toString(), entityId, uuid));
            var modelLocation = base.clone().add(-2.7, 0, 6);
            var model =
                    new Visuals.Instance(
                            modelId,
                            ++modelGeneration,
                            MODEL,
                            Visuals.Attachment.world(
                                    world.getKey().toString(),
                                    new Visuals.Vec(
                                            modelLocation.getX(),
                                            modelLocation.getY(),
                                            modelLocation.getZ())),
                            Visuals.Transform.IDENTITY,
                            List.of());
            if (visuals.put(viewer.getUniqueId(), model))
                modelBindings.put(
                        viewer.getUniqueId(),
                        Binding.model(world.getKey().toString(), modelId, model.generation()));
        }
        actors.add(
                owner.registerTarget(
                        UUID.randomUUID(),
                        Kind.PACKET_NPC,
                        Animations.HUMANOID,
                        provider(fakeBindings)));
        actors.add(owner.registerTarget(modelId, Kind.MODEL, modelRig, provider(modelBindings)));
    }

    private void reusePacket(Player viewer) {
        if (!Boolean.getBoolean("expertbridge.lab"))
            throw new IllegalStateException("Packet reuse fixture requires lab mode");
        var previous =
                actors.stream()
                        .filter(actor -> actor.kind() == Kind.PACKET_NPC)
                        .findFirst()
                        .orElseThrow();
        int slot = actors.indexOf(previous);
        Binding oldBinding = Objects.requireNonNull(fakeBindings.get(viewer.getUniqueId()));
        previous.close();
        stop();
        for (var entry : fakeBindings.entrySet()) {
            Player watcher = Bukkit.getPlayer(entry.getKey());
            if (watcher == null) continue;
            Binding binding = entry.getValue();
            UUID replacement = UUID.randomUUID();
            packets.remove(watcher, binding.entityId());
            packets.spawn(watcher, binding.entityId(), replacement, fakeLocation);
            entry.setValue(new Binding(binding.world(), binding.entityId(), replacement));
        }
        var next =
                owner.registerTarget(
                        previous.id(),
                        Kind.PACKET_NPC,
                        Animations.HUMANOID,
                        provider(fakeBindings));
        actors.set(slot, next);
        getLogger()
                .info(
                        "ANIM_REUSE id="
                                + oldBinding.entityId()
                                + " old_uuid="
                                + oldBinding.entityUuid()
                                + " new_uuid="
                                + fakeBindings.get(viewer.getUniqueId()).entityUuid()
                                + " old_generation="
                                + previous.generation()
                                + " new_generation="
                                + next.generation());
    }

    private void playerPair(Player viewer, String mode) {
        var left = owner.track(viewer.getUniqueId());
        var right =
                switch (mode) {
                    case "npc" ->
                            actors.stream()
                                    .filter(actor -> actor.kind() == Kind.NPC)
                                    .findFirst()
                                    .orElseThrow();
                    case "player" ->
                            owner.track(
                                    viewer.getWorld().getPlayers().stream()
                                            .filter(p -> p != viewer)
                                            .findFirst()
                                            .orElseThrow()
                                            .getUniqueId());
                    default -> throw new IllegalArgumentException("Unknown pair fixture");
                };
        var loop = new Playback(Loop.LOOP, 120, 1, 0, false);
        Scene result;
        try {
            result =
                    owner.playScene(
                            List.of(
                                    new Role("first", left, LAYER, WAVE, loop),
                                    new Role("second", right, LAYER, WAVE, loop)),
                            SceneStop.ALL_ON_PARTICIPANT_END,
                            Set.copyOf(sceneConsent),
                            Set.of(viewer.getUniqueId()));
        } catch (IllegalArgumentException denied) {
            getLogger().info("ANIM_DEMO_PAIR_DENIED " + denied.getMessage());
            return;
        }
        scene = result;
        sessions.add(scene);
    }

    private TargetProvider provider(Map<UUID, Binding> bindings) {
        return new TargetProvider() {
            @Override
            public boolean alive() {
                return !bindings.isEmpty();
            }

            @Override
            public Map<UUID, Binding> viewers() {
                var online = new HashMap<UUID, Binding>();
                bindings.forEach(
                        (id, binding) -> {
                            Player player = Bukkit.getPlayer(id);
                            if (player != null
                                    && player.getWorld()
                                            .getKey()
                                            .toString()
                                            .equals(binding.world())) online.put(id, binding);
                        });
                return online;
            }
        };
    }

    private void pose() {
        stop();
        var streams = new LinkedHashMap<Animations.Target, Stream>();
        for (var actor : actors) {
            var stream = owner.openStream(actor, LAYER);
            streams.put(actor, stream);
            sessions.add(stream);
        }
        publisher =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                this,
                                new Runnable() {
                                    long revision;

                                    @Override
                                    public void run() {
                                        revision++;
                                        float cycle = (float) Math.sin(revision * .34);
                                        streams.forEach(
                                                (target, stream) -> {
                                                    if (!stream.active()) return;
                                                    Map<String, Transform> values =
                                                            switch (target.kind()) {
                                                                case WOLF ->
                                                                        Map.of(
                                                                                "tail",
                                                                                rotation(
                                                                                        0, 1, 0,
                                                                                        cycle),
                                                                                "head",
                                                                                rotation(
                                                                                        1,
                                                                                        0,
                                                                                        0,
                                                                                        cycle
                                                                                                * .32f));
                                                                case MODEL ->
                                                                        target.rig() == loadRig
                                                                                ? Map.of()
                                                                                : Map.of(
                                                                                        "tail",
                                                                                        rotation(
                                                                                                0,
                                                                                                1,
                                                                                                0,
                                                                                                cycle));
                                                                default ->
                                                                        Map.of(
                                                                                "right_arm",
                                                                                arm(
                                                                                        1.1f
                                                                                                + .38f
                                                                                                        * cycle,
                                                                                        .86f),
                                                                                "head",
                                                                                rotation(
                                                                                        0,
                                                                                        1,
                                                                                        0,
                                                                                        cycle
                                                                                                * .45f));
                                                            };
                                                    if (loadMode) {
                                                        var full = new HashMap<>(values);
                                                        for (Bone bone : target.rig().bones())
                                                            full.putIfAbsent(
                                                                    bone.id(),
                                                                    rotation(
                                                                            0, 0, 1, cycle * .18f));
                                                        values = full;
                                                    }
                                                    stream.publish(
                                                            PoseFrame.full(revision, values));
                                                });
                                    }
                                },
                                0,
                                2);
    }

    private void clip(Clock clock) {
        stop();
        for (var actor : actors) {
            var asset =
                    switch (actor.kind()) {
                        case MODEL -> actor.rig() == loadRig ? LOAD_RIG : TAIL;
                        case WOLF -> new ActionId(TAIL.value() + "_wolf");
                        default -> WAVE;
                    };
            sessions.add(
                    owner.play(
                            actor, LAYER, asset, new Playback(Loop.LOOP, 120, 1, 0, false, clock)));
        }
    }

    private void controls(java.util.function.Consumer<Playing> action) {
        for (Session session : sessions) {
            if (session instanceof Playing playback && playback.active()) action.accept(playback);
            if (session instanceof Scene group)
                group.roles().values().stream().filter(Session::active).forEach(action);
        }
    }

    private void scene(Player viewer) {
        stop();
        var npcs =
                actors.stream()
                        .filter(
                                actor ->
                                        actor.kind() == Kind.NPC || actor.kind() == Kind.PACKET_NPC)
                        .toList();
        if (npcs.size() != 2) throw new IllegalStateException("Run setup first");
        var loop = new Playback(Loop.LOOP, 120, 1, 0, false);
        scene =
                owner.playScene(
                        List.of(
                                new Role("server_npc", npcs.getFirst(), LAYER, WAVE, loop),
                                new Role("packet_npc", npcs.getLast(), LAYER, WAVE, loop)),
                        SceneStop.ALL_ON_PARTICIPANT_END,
                        Set.of(),
                        Set.of(viewer.getUniqueId()));
        sessions.add(scene);
    }

    private void mixed(Player viewer) {
        stop();
        var npc =
                actors.stream().filter(actor -> actor.kind() == Kind.NPC).findFirst().orElseThrow();
        var packet =
                actors.stream()
                        .filter(actor -> actor.kind() == Kind.PACKET_NPC)
                        .findFirst()
                        .orElseThrow();
        var loop = new Playback(Loop.LOOP, 120, 1, 0, false);
        scene =
                owner.playScene(
                        List.of(new Role("server_npc", npc, LAYER, WAVE, loop)),
                        List.of(new StreamRole("packet_npc", packet, LAYER)),
                        SceneStop.ALL_ON_PARTICIPANT_END,
                        Set.of(),
                        Set.of(viewer.getUniqueId()));
        sessions.add(scene);
        var stream = scene.streams().get("packet_npc");
        publisher =
                Bukkit.getScheduler()
                        .runTaskTimer(
                                this,
                                new Runnable() {
                                    long revision;

                                    @Override
                                    public void run() {
                                        if (!stream.active()) return;
                                        float cycle = (float) Math.sin(++revision * .34);
                                        stream.publish(
                                                PoseFrame.full(
                                                        revision,
                                                        Map.of(
                                                                "right_arm",
                                                                arm(1.15f + cycle * .3f, .82f))));
                                    }
                                },
                                0,
                                2);
    }

    private void anchored(Player viewer) {
        stop();
        var npc =
                actors.stream().filter(actor -> actor.kind() == Kind.NPC).findFirst().orElseThrow();
        var zombie =
                actors.stream()
                        .filter(actor -> actor.kind() == Kind.ZOMBIE)
                        .findFirst()
                        .orElseThrow();
        var left = spawned.getFirst().getLocation();
        var right = spawned.get(1).getLocation();
        double x = (left.getX() + right.getX()) * .5 + .28;
        double z = (left.getZ() + right.getZ()) * .5;
        var root =
                new RootTransform(
                        left.getWorld().getKey().toString(),
                        new Visuals.Vec(x, left.getY(), z),
                        Quaternion.IDENTITY);
        var anchor =
                new SceneAnchor(
                        root,
                        Map.of(
                                "server_npc",
                                        new SceneOffset(
                                                new Animations.Vector(
                                                        (float) ((left.getX() - right.getX()) * .5),
                                                        0,
                                                        0),
                                                Quaternion.IDENTITY),
                                "zombie",
                                        new SceneOffset(
                                                new Animations.Vector(
                                                        (float) ((right.getX() - left.getX()) * .5),
                                                        0,
                                                        0),
                                                Quaternion.IDENTITY)));
        var loop = new Playback(Loop.LOOP, 120, 1, 0, false);
        scene =
                owner.playScene(
                        List.of(
                                new Role("server_npc", npc, LAYER, WAVE, loop),
                                new Role("zombie", zombie, LAYER, WAVE, loop)),
                        List.of(),
                        SceneStop.ALL_ON_PARTICIPANT_END,
                        Set.of(),
                        Set.of(viewer.getUniqueId()),
                        Optional.of(anchor));
        sessions.add(scene);
    }

    private void preview(Player viewer) {
        if (ui == null) throw new IllegalStateException("UI unavailable");
        UUID id = viewer.getUniqueId();
        closePreview(id);
        var document =
                new UiDocument(
                        PREVIEW,
                        20,
                        UiNodes.node("root", UiDocument.Kind.PANEL)
                                .size(260, 240)
                                .text("Animation preview")
                                .add(
                                        UiNodes.node("avatar", UiDocument.Kind.ENTITY_PREVIEW)
                                                .at(20, 22)
                                                .size(220, 200)
                                                .entityPreview(
                                                        UiEntityPreview.self(List.of(), 0xffa788ff))
                                                .build())
                                .build());
        UUID window = ui.open(id, document);
        var binding = Binding.preview(viewer.getWorld().getKey().toString(), window, "avatar");
        var target =
                owner.registerTarget(
                        UUID.randomUUID(),
                        Kind.PREVIEW,
                        Animations.HUMANOID,
                        provider(Map.of(id, binding)));
        previews.put(window, new Preview(id, target));
    }

    private void previewPose(Player viewer) {
        UUID id = viewer.getUniqueId();
        var entry =
                previews.entrySet().stream()
                        .filter(e -> e.getValue().viewer.equals(id))
                        .findFirst()
                        .orElseThrow();
        if (!ui.current(id, entry.getKey(), 1))
            throw new IllegalStateException("Preview is not ready");
        owner.play(
                entry.getValue().actor,
                Layer.additive("gui"),
                PREVIEW,
                new Playback(Loop.HOLD, 1, 1, 0, false));
    }

    private void closePreview(UUID viewer) {
        for (var entry : List.copyOf(previews.entrySet())) {
            if (!entry.getValue().viewer.equals(viewer)) continue;
            previews.remove(entry.getKey());
            entry.getValue().actor.close();
            ui.close(viewer, entry.getKey());
        }
    }

    private void markers() {
        stop();
        var mannequin =
                actors.stream().filter(actor -> actor.kind() == Kind.NPC).findFirst().orElseThrow();
        sessions.add(owner.play(mannequin, LAYER, MARKERS, Playback.ONCE));
    }

    private static Transform arm(float angle, float bend) {
        return new Transform(
                null, Animations.Quaternion.axisAngle(1, 0, 0, angle), null, null, bend);
    }

    private static Transform rotation(float x, float y, float z, float angle) {
        return Transform.rotate(Animations.Quaternion.axisAngle(x, y, z, angle));
    }

    private void stop() {
        if (publisher != null) {
            publisher.cancel();
            publisher = null;
        }
        sessions.forEach(Session::close);
        sessions.clear();
    }

    private void clear() {
        stop();
        loadMode = false;
        actors.forEach(Animations.Target::close);
        actors.clear();
        spawned.forEach(Entity::remove);
        spawned.clear();
        fakeBindings.forEach(
                (id, binding) -> {
                    Player viewer = Bukkit.getPlayer(id);
                    if (viewer != null && packets != null)
                        packets.remove(viewer, binding.entityId());
                });
        fakeBindings.clear();
        modelBindings.keySet().forEach(viewer -> visuals.remove(viewer, modelId));
        modelBindings.clear();
        loadModels.forEach(
                (id, bindings) -> bindings.keySet().forEach(viewer -> visuals.remove(viewer, id)));
        loadModels.clear();
    }

    @Override
    public void onDisable() {
        sceneConsent.clear();
        if (ui != null) {
            for (Preview preview : List.copyOf(previews.values())) closePreview(preview.viewer);
            ui.close();
        }
        clear();
        if (visuals != null) {
            visuals.unregister(MODEL);
            if (loadRig != null) visuals.unregister(LOAD_RIG);
        }
        if (owner != null) owner.close();
    }
}
