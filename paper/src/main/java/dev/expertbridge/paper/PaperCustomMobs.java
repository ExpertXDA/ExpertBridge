package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.ServerContentRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Flying;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlotGroup;

import java.util.Collection;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/** Binds cosmetic models to real entities. Hitboxes and eye height come from the server. */
final class PaperCustomMobs implements CustomMobs, Listener, AutoCloseable {
    private static final int LEASE_MILLIS = 5000;
    private static final NamespacedKey SCALE_KEY = Objects.requireNonNull(NamespacedKey.fromString("expertbridge:mob_scale"));
    private static final List<Visuals.Keyframe> REST = List.of(
            new Visuals.Keyframe(0, Visuals.Transform.IDENTITY), new Visuals.Keyframe(50, Visuals.Transform.IDENTITY));
    private record Registered(Owned owner, Definition definition, EntityType type, ContentRegistry.Entry entry) {}
    private record Playback(Clip clip, long started) {
        boolean expired(long now) { return !clip.loop() && now - started >= clip.durationMillis(); }
    }
    private static final class Presented {
        private final UUID id = UUID.randomUUID();
        private final Map<String, Playback> tracks = new HashMap<>();
        private long renewAt;
        private List<Visuals.Node> nodes;
    }
    private record Dimensions(Method handle, Method refresh) {
        private void refresh(LivingEntity actor) throws ReflectiveOperationException {
            refresh.invoke(handle.invoke(actor));
        }
    }

    private static final ClassValue<Optional<Dimensions>> DIMENSIONS = new ClassValue<>() {
        @Override protected Optional<Dimensions> computeValue(Class<?> type) {
            try {
                var handle = type.getMethod("getHandle");
                return Optional.of(new Dimensions(handle, handle.getReturnType().getMethod("refreshDimensions")));
            } catch (NoSuchMethodException unavailable) {
                return Optional.empty();
            }
        }
    };

    // Paper exposes transient modifiers; the shared Bukkit API used to compile this module does not.
    private static final ClassValue<Optional<Method>> ADD_TRANSIENT_SCALE = new ClassValue<>() {
        @Override protected Optional<Method> computeValue(Class<?> type) {
            try {
                return Optional.of(type.getMethod("addTransientModifier", AttributeModifier.class));
            } catch (NoSuchMethodException unavailable) {
                return Optional.empty();
            }
        }
    };

    private final Thread thread = Thread.currentThread();
    private final Visuals visuals;
    private final ServerContentRegistry registry;
    private final PaperCustomItems items;
    private final Map<String, Owned> owners = new HashMap<>();
    private final Map<ActionId, Registered> definitions = new HashMap<>();
    private final Map<UUID, Bound> entities = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Runnable> pendingEvents = new ConcurrentLinkedQueue<>();
    private boolean closed;
    private boolean catalogDirty;

    PaperCustomMobs(Visuals visuals, ServerContentRegistry registry, PaperCustomItems items) {
        this.visuals = Objects.requireNonNull(visuals);
        this.registry = registry;
        this.items = Objects.requireNonNull(items);
    }

    @Override public Owner owner(String pluginName) {
        checkThread();
        Objects.requireNonNull(pluginName);
        boolean enabled = java.util.Arrays.stream(Bukkit.getPluginManager().getPlugins())
                .anyMatch(plugin -> plugin.isEnabled() && plugin.getName().equalsIgnoreCase(pluginName));
        if (closed || !enabled) throw new IllegalStateException("Custom mob owner is unavailable");
        return owners.computeIfAbsent(pluginName.toLowerCase(Locale.ROOT), Owned::new);
    }

    boolean catalogChanged() {
        boolean changed = catalogDirty;
        catalogDirty = false;
        return changed;
    }

    @Override public Collection<Definition> definitions() {
        checkThread();
        return definitions.values().stream().map(Registered::definition).toList();
    }

    void release(String pluginName) {
        checkThread();
        var owner = owners.get(pluginName.toLowerCase(Locale.ROOT));
        if (owner != null) owner.close();
    }

    void refresh() {
        checkThread();
        for (Runnable event; (event = pendingEvents.poll()) != null;) event.run();
        long now = now();
        for (var bound : List.copyOf(entities.values())) {
            if (bound.verifyUnload) {
                // Leaf can unload and re-track the same native entity in one world tick.
                if (Bukkit.getEntity(bound.entityId()) != bound.actor) {
                    bound.close();
                    continue;
                }
                if (!bound.actor.isValid()) continue;
                bound.verifyUnload = false;
            }
            if (bound.actor == null) {
                if (!bound.restorePending || !(Bukkit.getEntity(bound.entityId()) instanceof LivingEntity loaded)
                        || !loaded.isValid()) continue;
                if (!bound.attach(loaded)) {
                    bound.close();
                    continue;
                }
            }
            // Bukkit validity includes being alive; a tracked corpse is still in the world.
            if (bound.dying ? Bukkit.getEntity(bound.entityId()) == bound.actor : bound.actor.isValid()) bound.refresh(now);
            else bound.close();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void entitiesUnloaded(EntitiesUnloadEvent event) {
        for (var entity : event.getEntities()) {
            if (!(entity instanceof LivingEntity)) continue;
            boolean persistent = entity.isPersistent();
            boolean dead = entity.isDead();
            onBinding(entity, bound -> {
                if (bound.actor == null) bound.restorePending = false;
                else if (bound.actor == entity) {
                    if (bound.dying) bound.close();
                    else if (!persistent) bound.verifyUnload = true;
                    else if (dead) bound.close();
                    else bound.suspend();
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void entitiesLoaded(EntitiesLoadEvent event) {
        for (var entity : event.getEntities()) {
            onBinding(entity, bound -> {
                if (bound.actor == null) bound.restorePending = true;
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damaged(EntityDamageEvent event) {
        if (event.getFinalDamage() <= 0) return;
        onActor(event.getEntity(), bound -> bound.trigger(Motion.HURT));
        if (event instanceof EntityDamageByEntityEvent attack) {
            onActor(attack.getDamager(), bound -> bound.trigger(Motion.ATTACK));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void projectileLaunched(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof LivingEntity shooter)) return;
        onActor(shooter, bound -> bound.trigger(Motion.ATTACK));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        onActor(event.getEntity(), this::playDeath);
    }

    private void playDeath(Bound bound) {
        var skin = bound.skin();
        var deathClip = skin.motion().get(Motion.DEATH);
        if (deathClip == null) {
            bound.close();
            return;
        }
        bound.dying = true;
        bound.actions.clear();
        bound.motion = Motion.DEATH;
        bound.locomotion = new Playback(skin.clips().get(deathClip), now());
        bound.trackLayers = null;
    }

    private void onActor(Entity entity, Consumer<Bound> action) {
        onBinding(entity, bound -> {
            if (bound.actor == entity) action.accept(bound);
        });
    }

    private void onBinding(Entity entity, Consumer<Bound> action) {
        UUID id = entity.getUniqueId();
        Bound bound = entities.get(id);
        if (bound == null) return;
        if (Thread.currentThread() == thread) action.accept(bound);
        else pendingEvents.add(() -> {
            // A new binding with the same UUID must not inherit a worker's event.
            if (entities.get(id) == bound) action.accept(bound);
        });
    }

    private static long now() { return System.nanoTime() / 1_000_000; }

    @Override public void close() {
        checkThread();
        closed = true;
        List.copyOf(owners.values()).forEach(Owned::close);
        pendingEvents.clear();
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }

    private final class Owned implements Owner {
        private final String key;

        private Owned(String key) { this.key = key; }

        @Override public void register(Definition definition) {
            active();
            Objects.requireNonNull(definition);
            var type = Registry.ENTITY_TYPE.get(NamespacedKey.fromString(definition.entityType()));
            if (type == null || !type.isAlive() || !type.isSpawnable() || type == EntityType.PLAYER)
                throw new IllegalArgumentException("Unsupported native mob type: " + definition.entityType());
            for (var variant : definition.variants().values()) {
                var asset = visuals.definition(variant.asset()).orElseThrow(
                        () -> new IllegalArgumentException("Unregistered custom mob asset: " + variant.asset()));
                var parts = asset.parts().stream().collect(java.util.stream.Collectors.toMap(Visuals.Part::key, part -> part));
                for (var node : variant.nodes()) {
                    var part = parts.get(node.key());
                    if (part == null)
                        throw new IllegalArgumentException("Unknown custom mob model node: " + node.key());
                    if (node.model() >= part.models().size() || node.tip() >= part.models().size())
                        throw new IllegalArgumentException("Invalid model or tip index on mob node: " + node.key());
                    if (node.path().stream().anyMatch(attachment -> attachment.bone() == Visuals.Bone.MOB_BODY))
                        throw new IllegalArgumentException("Mob body cannot attach a path on mob node: " + node.key());
                }
                if (variant.clips().values().stream().anyMatch(clip -> !parts.keySet().containsAll(clip.tracks().keySet())))
                    throw new IllegalArgumentException("Custom mob clip references an unknown model node");
                if (variant.body() == Body.REPLACE && asset.parts().stream().noneMatch(
                        part -> part.kind() == Visuals.Kind.MODEL && part.view() != Visuals.View.FIRST_PERSON
                                && !variant.equipment().containsKey(part.key())))
                    throw new IllegalArgumentException("Replacement mob needs a world model");
                variant.equipment().forEach((name, rule) -> {
                    var part = parts.get(name);
                    if (part == null || part.kind() != Visuals.Kind.MODEL
                            || rule.models().values().stream().anyMatch(index -> index >= part.models().size()))
                        throw new IllegalArgumentException("Invalid equipment model on mob node: " + name);
                });
            }
            var old = definitions.get(definition.id());
            if (old == null && definitions.size() >= 256)
                throw new IllegalStateException("Custom mob definition capacity reached");
            var entry = registry.register(definition.id(), key, ContentRegistry.Kind.MOB, definition.revision());
            definitions.put(definition.id(), new Registered(this, definition, type, entry));
            catalogDirty = true;
        }

        @Override public Optional<Mob> spawn(ActionId type, String variant, Position position) {
            var registered = owned(type, variant);
            if (entities.size() >= 512) return Optional.empty();
            var world = Bukkit.getWorld(position.world());
            var point = position.coordinates();
            if (world == null || point.y() < world.getMinHeight() || point.y() >= world.getMaxHeight()
                    || !world.isChunkLoaded((int) Math.floor(point.x()) >> 4, (int) Math.floor(point.z()) >> 4))
                return Optional.empty();
            var entity = world.spawnEntity(new Location(world, point.x(), point.y(), point.z(),
                    position.yaw(), position.pitch()), registered.type());
            try {
                var bound = bind(entity.getUniqueId(), type, variant);
                if (bound.isEmpty()) entity.remove();
                return bound;
            } catch (RuntimeException error) {
                entity.remove();
                throw error;
            }
        }

        @Override public Optional<Mob> bind(UUID id, ActionId type, String variant) {
            var registered = owned(type, variant);
            if (!(Bukkit.getEntity(id) instanceof LivingEntity entity)
                    || !entity.isValid() || entity.isDead() || entity.getType() != registered.type()
                    || entities.containsKey(id) || entities.size() >= 512) return Optional.empty();
            var mob = new Bound(registered, id, variant);
            if (!mob.attach(entity)) return Optional.empty();
            entities.put(id, mob);
            return Optional.of(mob);
        }

        @Override public void close() {
            checkThread();
            if (!owners.remove(key, this)) return;
            definitions.values().removeIf(registered -> {
                if (registered.owner() != this) return false;
                registry.remove(registered.entry());
                catalogDirty = true;
                return true;
            });
            for (var bound : List.copyOf(entities.values())) if (bound.registered.owner() == this) bound.close();
        }

        private Registered owned(ActionId id, String variant) {
            active();
            var registered = definitions.get(id);
            if (registered == null || registered.owner() != this
                    || !registered.definition().variants().containsKey(variant))
                throw new IllegalArgumentException("Unknown owned custom mob or variant");
            return registered;
        }

        private void active() {
            checkThread();
            if (owners.get(key) != this) throw new IllegalStateException("Custom mob owner is closed");
        }
    }

    private final class Bound implements Mob {
        private final Registered registered;
        private final UUID id;
        private LivingEntity actor;
        private final Map<UUID, Presented> rendered = new HashMap<>();
        private final Map<String, Playback> actions = new LinkedHashMap<>();
        private String variant;
        private long revision = 1;
        private String dimension;
        private Motion motion;
        private Playback locomotion;
        private Map<String, Playback> trackLayers;
        private Location previousPosition;
        private List<Visuals.Node> equipmentNodes;
        private EnumMap<EquipmentSlot, ItemKeys> equipmentKeys;
        private boolean dying;
        private boolean restorePending, verifyUnload;

        private Bound(Registered registered, UUID id, String variant) {
            this.registered = registered;
            this.id = id;
            this.variant = variant;
        }

        private boolean attach(LivingEntity actor) {
            if (actor.getType() != registered.type() || !setScale(actor, skin().scale())) return false;
            this.actor = actor;
            restorePending = false;
            verifyUnload = false;
            dimension = actor.getWorld().getKey().toString();
            return true;
        }

        private void suspend() {
            clearModel();
            actor = null;
            restorePending = false;
            verifyUnload = false;
            previousPosition = null;
            motion = null;
            locomotion = null;
            trackLayers = null;
            equipmentNodes = null;
            equipmentKeys = null;
        }

        @Override public UUID entityId() { return id; }
        @Override public String variant() { checkThread(); return variant; }
        @Override public long revision() { checkThread(); return revision; }

        @Override public Optional<Bounds> bounds() {
            checkThread();
            return live() ? Optional.of(new Bounds(actor.getWidth(), actor.getHeight(), actor.getEyeHeight()))
                    : Optional.empty();
        }

        @Override public boolean setVariant(long expectedRevision, String variant) {
            checkThread();
            if (!live() || revision != expectedRevision) return false;
            var skin = registered.definition().variants().get(variant);
            if (skin == null) throw new IllegalArgumentException("Unknown custom mob variant");
            if (this.variant.equals(variant)) return setScale(actor, skin.scale());
            long next = Math.incrementExact(revision);
            if (!setScale(actor, skin.scale())) return false;
            var previousClips = skin().clips();
            this.variant = variant;
            revision = next;
            actions.keySet().removeIf(name -> !Objects.equals(previousClips.get(name), skin.clips().get(name)));
            motion = null;
            locomotion = null;
            trackLayers = null;
            equipmentNodes = null;
            equipmentKeys = null;
            clearModel();
            return true;
        }

        @Override public boolean play(String name, double speed) {
            checkThread();
            return live() && start(name, speed);
        }

        @Override public boolean stop(String name) {
            checkThread();
            if (entities.get(id) != this || dying) return false;
            var stopped = actions.remove(name);
            if (stopped != null) trackLayers = null;
            return stopped != null && !stopped.expired(now());
        }

        private boolean start(String name, double speed) {
            var clip = skin().clips().get(name);
            if (clip == null) return false;
            if (!Double.isFinite(speed) || speed < .125 || speed > 8 || clip.durationMillis() / speed > 60_000)
                throw new IllegalArgumentException("Playback speed exceeds animation timing limits");
            if (speed != 1) clip = retime(clip, speed);
            actions.remove(name);
            actions.put(name, new Playback(clip, now()));
            trackLayers = null;
            return true;
        }

        private void trigger(Motion event) {
            if (dying) return;
            var name = skin().motion().get(event);
            if (name != null) start(name, 1);
        }

        private Variant skin() { return registered.definition().variants().get(variant); }

        @Override public void close() {
            checkThread();
            if (!entities.remove(entityId(), this)) return;
            var previous = actor;
            suspend();
            actions.clear();
            if (previous != null && previous.isValid() && !previous.isDead()) setScale(previous, null);
        }

        private boolean live() {
            return actor != null && entities.get(entityId()) == this && actor.isValid() && !actor.isDead();
        }

        private void refresh(long now) {
            var skin = skin();
            var actualDimension = actor.getWorld().getKey().toString();
            if (!dimension.equals(actualDimension)) {
                // Dimension travel can replace the native handle without preserving transient modifiers.
                if (!setScale(actor, skin.scale())) {
                    close();
                    return;
                }
                dimension = actualDimension;
                clearModel();
                previousPosition = null;
            }
            var position = actor.getLocation();
            updateMotion(skin, position, now);
            if (!dying || equipmentNodes == null) refreshEquipment(skin);
            var viewers = actor.getTrackedBy();
            rendered.entrySet().removeIf(entry -> {
                var viewer = Bukkit.getPlayer(entry.getKey());
                if (viewer != null && viewers.contains(viewer) && visible(viewer, position)) return false;
                visuals.remove(entry.getKey(), entry.getValue().id);
                return true;
            });
            int required = skin.body() == Body.REPLACE ? Visuals.MOB_BODY_VERSION : 9;
            for (var viewer : viewers) {
                var viewerId = viewer.getUniqueId();
                if (!visible(viewer, position) || visuals.version(viewerId) < required) continue;
                var current = rendered.get(viewerId);
                if (current != null && now >= current.renewAt) {
                    if (visuals.lease(viewerId, List.of(current.id), LEASE_MILLIS)) current.renewAt = now + 1000;
                    else {
                        visuals.remove(viewerId, current.id);
                        rendered.remove(viewerId);
                        current = null;
                    }
                }
                if (current == null) {
                    if (visuals.definition(skin.asset()).isEmpty()) continue;
                    if (!visuals.ready(viewerId, skin.asset())) {
                        visuals.prepare(viewerId, skin.asset());
                        continue;
                    }
                    current = new Presented();
                }
                if (!equipmentNodes.equals(current.nodes)) {
                    var bone = skin.body() == Body.REPLACE ? Visuals.Bone.MOB_BODY : Visuals.Bone.BODY_ROOT;
                    var attachment = Visuals.Attachment.entity(dimension, entityId(), bone, Visuals.Vec.ZERO);
                    var instance = new Visuals.Instance(current.id, revision, skin.asset(), attachment,
                            skin.transform(), equipmentNodes);
                    if (!visuals.put(viewerId, instance)) continue;
                    if (current.nodes == null) {
                        visuals.lease(viewerId, List.of(current.id), LEASE_MILLIS);
                        current.renewAt = now + 1000;
                        rendered.put(viewerId, current);
                    }
                    current.nodes = equipmentNodes;
                }
                animate(viewerId, current, tracks(), now);
            }
            previousPosition = position;
        }

        private void refreshEquipment(Variant skin) {
            if (skin.equipment().isEmpty()) {
                equipmentNodes = skin.nodes();
                return;
            }
            if (equipmentKeys == null) {
                equipmentKeys = new EnumMap<>(EquipmentSlot.class);
                skin.equipment().values().forEach(rule -> equipmentKeys.put(rule.slot(), ItemKeys.EMPTY));
            }
            var nativeEquipment = actor.getEquipment();
            boolean changed = equipmentNodes == null;
            for (var entry : equipmentKeys.entrySet()) {
                var previous = entry.getValue();
                var stack = nativeEquipment == null ? null : nativeEquipment.getItem(switch (entry.getKey()) {
                    case MAIN_HAND -> org.bukkit.inventory.EquipmentSlot.HAND;
                    case OFF_HAND -> org.bukkit.inventory.EquipmentSlot.OFF_HAND;
                    case HEAD -> org.bukkit.inventory.EquipmentSlot.HEAD;
                    case CHEST -> org.bukkit.inventory.EquipmentSlot.CHEST;
                    case LEGS -> org.bukkit.inventory.EquipmentSlot.LEGS;
                    case FEET -> org.bukkit.inventory.EquipmentSlot.FEET;
                    case BODY -> org.bukkit.inventory.EquipmentSlot.BODY;
                    case SADDLE -> org.bukkit.inventory.EquipmentSlot.SADDLE;
                });
                var material = stack == null || stack.getAmount() <= 0 ? Material.AIR : stack.getType();
                var custom = material.isAir() ? null : items.registeredType(stack).orElse(null);
                if (previous.material() != material || !Objects.equals(previous.custom(), custom)) {
                    entry.setValue(new ItemKeys(custom, material));
                    changed = true;
                }
            }
            if (!changed) return;
            var nodes = new LinkedHashMap<String, Visuals.Node>();
            skin.nodes().forEach(node -> nodes.put(node.key(), node));
            skin.equipment().forEach((name, rule) -> {
                var keys = equipmentKeys.get(rule.slot());
                var model = keys.custom() == null ? null : rule.models().get(keys.custom());
                if (model == null && !keys.material().isAir())
                    model = rule.models().get(new ActionId(keys.material().getKey().toString()));
                var previous = nodes.get(name);
                nodes.put(name, new Visuals.Node(name, model != null,
                        previous == null ? Visuals.Transform.IDENTITY : previous.transform(), model == null ? 0 : model,
                        previous == null ? 0 : previous.tip(), previous == null ? List.of() : previous.path(),
                        previous != null && previous.throughView()));
            });
            equipmentNodes = List.copyOf(nodes.values());
        }

        private void updateMotion(Variant skin, Location position, long now) {
            if (skin.clips().isEmpty()) return;
            Motion next = motion(position);
            if (motion != next) {
                motion = next;
                var name = skin.motion().getOrDefault(next, skin.motion().get(Motion.IDLE));
                var clip = name == null ? null : skin.clips().get(name);
                if (clip == null && locomotion != null) {
                    locomotion = null;
                    trackLayers = null;
                } else if (clip != null && (next == Motion.DEATH || locomotion == null || locomotion.clip() != clip)) {
                    locomotion = new Playback(clip, now);
                    trackLayers = null;
                }
            }
            if (!actions.isEmpty() && actions.values().removeIf(play -> play.expired(now))) trackLayers = null;
        }

        private Map<String, Playback> tracks() {
            if (trackLayers != null) return trackLayers;
            if (locomotion == null && actions.isEmpty()) return Map.of();
            var tracks = new HashMap<String, Playback>();
            if (locomotion != null)
                locomotion.clip().tracks().keySet().forEach(node -> tracks.put(node, locomotion));
            for (var play : actions.values()) {
                play.clip().tracks().keySet().forEach(node -> tracks.merge(node, play, (old, added) ->
                        old.clip().priority() > added.clip().priority() ? old : added));
            }
            trackLayers = tracks;
            return trackLayers;
        }

        private Motion motion(Location position) {
            if (dying) return Motion.DEATH;
            if (actor.isSwimming() || actor.isInWater()) return Motion.SWIM;
            if (actor instanceof Flying || actor.isGliding()) return Motion.FLY;
            if (previousPosition == null) return Motion.IDLE;
            double dy = position.getY() - previousPosition.getY();
            if (!actor.isOnGround()) {
                if (dy > .08 || motion == Motion.JUMP && dy >= 0) return Motion.JUMP;
                if (dy < -.08 || motion == Motion.JUMP || motion == Motion.FALL) return Motion.FALL;
            }
            double horizontal = Math.hypot(position.getX() - previousPosition.getX(),
                    position.getZ() - previousPosition.getZ());
            if (horizontal > .52) return Motion.RUN;
            return horizontal > .035 ? Motion.WALK : Motion.IDLE;
        }

        private boolean visible(Player viewer, Location position) {
            return viewer.isOnline() && viewer.getWorld() == actor.getWorld() && viewer.canSee(actor)
                    && viewer.getLocation().distanceSquared(position) <= 64 * 64;
        }

        private void clearModel() {
            rendered.forEach((viewer, current) -> visuals.remove(viewer, current.id));
            rendered.clear();
        }
    }

    private record ItemKeys(ActionId custom, Material material) {
        private static final ItemKeys EMPTY = new ItemKeys(null, Material.AIR);
    }

    private void animate(UUID viewer, Presented current, Map<String, Playback> tracks, long now) {
        var active = current.tracks.keySet().iterator();
        while (active.hasNext()) {
            String node = active.next();
            if (!tracks.containsKey(node)
                    && visuals.animateAt(viewer, new Visuals.Animation(current.id, node, REST, false), 0)) active.remove();
        }
        tracks.forEach((node, play) -> {
            if (current.tracks.get(node) == play) return;
            long elapsed = Math.max(0, now - play.started());
            int duration = play.clip().durationMillis();
            int offset = (int) (play.clip().loop() ? elapsed % duration : Math.min(duration, elapsed));
            if (visuals.animateAt(viewer,
                    new Visuals.Animation(current.id, node, play.clip().tracks().get(node), play.clip().loop()), offset))
                current.tracks.put(node, play);
        });
    }

    private static Clip retime(Clip clip, double speed) {
        var tracks = new HashMap<String, List<Visuals.Keyframe>>();
        int minimumDuration = clip.tracks().values().stream().mapToInt(frames -> frames.size() - 1).max().orElseThrow();
        int duration = Math.max(minimumDuration, (int) Math.round(clip.durationMillis() / speed));
        clip.tracks().forEach((node, frames) -> {
            var output = new java.util.ArrayList<Visuals.Keyframe>(frames.size());
            for (int i = 0; i < frames.size(); i++) {
                var frame = frames.get(i);
                int minimum = i == 0 ? 0 : output.getLast().millis() + 1;
                int maximum = duration - (frames.size() - i - 1);
                int time = i == frames.size() - 1 ? duration
                        : Math.clamp((int) Math.round(frame.millis() / speed), minimum, maximum);
                output.add(new Visuals.Keyframe(time, frame.transform()));
            }
            tracks.put(node, output);
        });
        return new Clip(tracks, clip.loop(), clip.priority());
    }

    private static boolean setScale(LivingEntity actor, Double scale) {
        var attribute = actor.getAttribute(Attribute.SCALE);
        if (attribute == null) return false;
        if (scale != null && Math.abs(attribute.getValue() - scale) <= 1e-9) return true;
        AttributeModifier previous = null;
        double additiveBase = attribute.getBaseValue();
        double baseFactor = 1;
        double totalFactor = 1;
        for (var modifier : attribute.getModifiers()) {
            if (modifier.getKey().equals(SCALE_KEY)) {
                previous = modifier;
                continue;
            }
            switch (modifier.getOperation()) {
                case ADD_NUMBER -> additiveBase += modifier.getAmount();
                case ADD_SCALAR -> baseFactor += modifier.getAmount();
                case MULTIPLY_SCALAR_1 -> totalFactor *= 1 + modifier.getAmount();
            }
        }
        if (scale == null && previous == null) return true;
        // The native attribute adds numbers before applying both multiplicative operations.
        double multiplier = baseFactor * totalFactor;
        if (scale != null && (multiplier == 0 || !Double.isFinite(multiplier))) return false;
        double delta = scale == null ? 0 : scale / multiplier - additiveBase;
        if (!Double.isFinite(delta)) return false;
        var dimensions = DIMENSIONS.get(actor.getClass()).orElse(null);
        var addTransient = ADD_TRANSIENT_SCALE.get(attribute.getClass()).orElse(null);
        if (dimensions == null || addTransient == null) return false;
        var next = delta == 0 ? null : new AttributeModifier(SCALE_KEY, delta, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY);
        if (previous != null) attribute.removeModifier(previous);
        ReflectiveOperationException failure = null;
        try {
            if (next != null) addTransient.invoke(attribute, next);
            if (scale == null || Math.abs(attribute.getValue() - scale) <= 1e-9) {
                // Leaf otherwise refreshes changed attributes only when this mob actually ticks.
                dimensions.refresh(actor);
                return true;
            }
        } catch (ReflectiveOperationException error) {
            failure = error;
        }
        try {
            if (next != null) attribute.removeModifier(next);
            if (previous != null) addTransient.invoke(attribute, previous);
            dimensions.refresh(actor);
        } catch (ReflectiveOperationException rollback) {
            if (failure == null) failure = rollback;
            else failure.addSuppressed(rollback);
        }
        if (failure != null) throw new IllegalStateException("Could not refresh native mob bounds", failure);
        return false;
    }
}
