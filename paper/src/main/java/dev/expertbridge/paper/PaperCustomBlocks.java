package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.core.ServerContentRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/** Persistent physical carrier blocks. The world transport only tracks chunks with models. */
final class PaperCustomBlocks implements CustomBlocks, Listener, AutoCloseable {
    private static final Lifecycle NO_LIFECYCLE = new Lifecycle() {};
    private static final int NATIVE_CHECKS_PER_REFRESH = 256;
    private record Type(Owned owner, Definition definition, Map<String, BlockData> carriers, Policy policy,
                        StateSelector selector, Lifecycle lifecycle, ContentRegistry.Entry entry,
                        Map<String, Map<BlockData, String>> nativeGroups) {}
    private record Saved(String plugin, ActionId type, String state, long revision, String carrier,
                         Map<String, Value> properties, long stateSince) {}
    private record NativeBlock(Block block, Saved saved, Type type, BlockEvent event) {}
    private record DestructionChunk(UUID world, int x, int z) {}
    private record Placement(Type type, Saved prior, BlockEvent event) {}
    private record ModelOverride(Owned owner, Model model, long since) {}

    private final BridgePlugin host;
    private final ServerContentRegistry registry;
    private final PaperBlockModels models;
    private final PaperCustomItems items;
    private final Thread thread = Thread.currentThread();
    private final Map<String, Owned> owners = new HashMap<>();
    private final Map<ActionId, Type> types = new HashMap<>();
    private final Map<ActionId, Type> byPlacementItem = new HashMap<>();
    private final Map<Position, ModelOverride> modelOverrides = new HashMap<>();
    private final Map<BlockPlaceEvent, Placement> pendingPlacements = new IdentityHashMap<>();
    private Map<DestructionChunk, List<NativeBlock>> pendingDestructions = new LinkedHashMap<>();
    private boolean destructionScheduled;
    private final Set<Position> deciding = new HashSet<>();
    private final LinkedHashMap<Position, BlockData> nativeBlocks = new LinkedHashMap<>();
    private Set<Position> pendingNativeChecks = new LinkedHashSet<>();
    private final LoadedBlockPositions loadedPositions = new LoadedBlockPositions();
    private int lifecycleTypes;
    private int useSoundTypes;
    private boolean closed;
    private boolean seededLoadedBlocks;
    private Set<ActionId> pendingDefinitions = new HashSet<>();

    PaperCustomBlocks(BridgePlugin host, ServerContentRegistry registry, WorldVisuals world, PaperCustomItems items) {
        this.host = host;
        this.registry = registry;
        this.items = items;
        models = new PaperBlockModels(world);
    }

    @Override public Owner owner(String pluginName) {
        checkThread();
        Objects.requireNonNull(pluginName);
        String key = pluginName.toLowerCase(Locale.ROOT);
        boolean enabled = java.util.Arrays.stream(Bukkit.getPluginManager().getPlugins())
                .anyMatch(plugin -> plugin.isEnabled() && plugin.getName().equalsIgnoreCase(pluginName));
        if (closed || !enabled) throw new IllegalStateException("Custom block owner is unavailable");
        return owners.computeIfAbsent(key, Owned::new);
    }

    @Override public boolean hasStoredCarrier(Position position) {
        return loadedPositions.hasStoredCarrier(position);
    }

    @Override public Optional<Instance> block(Position position) {
        checkThread();
        var physical = loadedBlock(position);
        if (physical == null) return Optional.empty();
        var saved = readCurrent(physical);
        if (saved == null) return Optional.empty();
        if (!matches(physical, saved)) {
            // Direct edits can bypass the break event. Retire the obsolete projection on discovery.
            modelOverrides.remove(position);
            models.set(physical, null, null, 0);
            return Optional.empty();
        }
        var type = activeType(saved);
        return type == null ? Optional.empty() : Optional.of(instance(position, saved, type));
    }

    private boolean catalogDirty;

    boolean catalogChanged() {
        boolean changed = catalogDirty;
        catalogDirty = false;
        return changed;
    }

    @Override public Collection<Definition> definitions() {
        checkThread();
        return types.values().stream().map(Type::definition).toList();
    }

    void release(String pluginName) {
        checkThread();
        var owner = owners.get(pluginName.toLowerCase(Locale.ROOT));
        if (owner != null) owner.close();
    }

    @Override public void close() {
        checkThread();
        closed = true;
        List.copyOf(owners.values()).forEach(Owned::close);
        pendingPlacements.clear();
        pendingDestructions.clear();
        nativeBlocks.clear();
        pendingNativeChecks.clear();
        loadedPositions.clear();
        modelOverrides.clear();
        pendingDefinitions.clear();
        models.close();
    }

    void refreshModels() {
        checkThread();
        if (!pendingDefinitions.isEmpty()) refreshDefinitions();
        refreshNativeBlocks();
        models.refresh();
    }

    boolean flushChangedModels() {
        flushNativeChecks();
        return models.flushChanged();
    }

    private void refreshDefinitions() {
        var affected = pendingDefinitions;
        pendingDefinitions = new HashSet<>();
        if (!seededLoadedBlocks) {
            for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) {
                forEachSaved(chunk, (block, saved) -> loadedPositions.add(saved.type(), position(block)));
                loadedPositions.indexed(world.getUID(), chunk.getX(), chunk.getZ());
            }
            seededLoadedBlocks = true;
        }
        for (var entry : loadedPositions.positions(affected)) {
            var position = entry.position();
            var block = loadedBlock(position);
            var saved = block == null ? null : read(block);
            if (saved == null || !saved.type().equals(entry.type())) {
                loadedPositions.remove(entry.type(), position);
                if (saved != null) loadedPositions.add(saved.type(), position);
            }
            if (saved != null) restorePresentation(block, saved, false);
            else {
                nativeBlocks.remove(position);
                if (block != null) models.set(block, null, null, 0);
            }
        }
    }

    private class Owned implements Owner {
        private final String key;

        private Owned(String key) { this.key = key; }

        @Override public void register(Definition definition, Policy policy) {
            register(definition, policy, Instance::state);
        }

        @Override public void register(Definition definition, Policy policy, StateSelector selector) {
            register(definition, policy, selector, NO_LIFECYCLE);
        }

        @Override public void register(Definition definition, Policy policy, StateSelector selector, Lifecycle lifecycle) {
            active();
            Objects.requireNonNull(definition);
            Objects.requireNonNull(policy);
            Objects.requireNonNull(selector);
            Objects.requireNonNull(lifecycle);
            var old = types.get(definition.id());
            if (old == null && types.size() >= 256) throw new IllegalStateException("Custom block definition capacity reached");
            var carriers = new HashMap<String, BlockData>();
            definition.carriers().forEach((state, serialized) -> {
                var data = Bukkit.createBlockData(serialized);
                var material = data.getMaterial();
                if (material.isAir() || !material.isSolid() || material.hasGravity()
                        || definition.models().containsKey(state) && blockEntityCarrier(material))
                    throw new IllegalArgumentException("The state needs a stable solid carrier: " + serialized);
                carriers.put(state, data);
            });
            var nativeGroups = nativeGroups(definition, carriers);
            if (old != null && old.owner() == this && !carriers.keySet().containsAll(old.carriers().keySet()))
                throw new IllegalArgumentException("Cannot remove persisted custom block states: " + definition.id());
            if (old != null && old.owner() == this && !compatible(old.definition().defaults(), definition.defaults()))
                throw new IllegalArgumentException("Cannot remove or change the type of persisted properties: " + definition.id());
            definition.placementItem().ifPresent(item -> {
                var linked = byPlacementItem.get(item);
                if (item.equals(definition.id()) || linked != null && linked != old)
                    throw new IllegalArgumentException("Placement item already assigned: " + item);
                registry.find(item).ifPresent(registered -> {
                    if (registered.kind() != ContentRegistry.Kind.ITEM || !registered.owner().equals(key))
                        throw new IllegalArgumentException("Placement must use a custom item owned by this plugin: " + item);
                });
            });
            var entry = registry.register(definition.id(), key, ContentRegistry.Kind.BLOCK, definition.revision());
            var replacement = new Type(this, definition, Map.copyOf(carriers), policy, selector, lifecycle, entry, nativeGroups);
            types.put(definition.id(), replacement);
            catalogDirty = true;
            if (old != null) old.definition().placementItem().ifPresent(item -> byPlacementItem.remove(item, old));
            definition.placementItem().ifPresent(item -> byPlacementItem.put(item, replacement));
            if (old != null && old.lifecycle() != NO_LIFECYCLE) lifecycleTypes--;
            if (lifecycle != NO_LIFECYCLE) lifecycleTypes++;
            if (old != null && useSound(old)) useSoundTypes--;
            if (useSound(replacement)) useSoundTypes++;
            if (usesPresentation(replacement) || old != null && usesPresentation(old))
                pendingDefinitions.add(definition.id());
        }

        @Override public Optional<Instance> place(Position position, ActionId typeId) {
            active();
            var type = types.get(typeId);
            if (type == null || type.owner() != this) throw new IllegalArgumentException("Unknown owned custom block");
            var physical = loadedBlock(position);
            if (physical == null || !physical.getType().isAir()) return Optional.empty();
            var placed = new Instance(position, typeId, type.definition().defaultState(), 1, type.definition().defaults());
            var event = event(EventKind.PLACE, placed, null, null, null);
            if (!permit(type, event, null) || types.get(typeId) != type || loadedBlock(position) == null
                    || !physical.getType().isAir()) return Optional.empty();
            write(physical, type, placed, read(physical), System.currentTimeMillis());
            observed(type, event);
            return Optional.of(placed);
        }

        @Override public Optional<Instance> setState(Position position, long expectedRevision, String state) {
            active();
            var physical = loadedBlock(position);
            if (physical == null) return Optional.empty();
            var saved = readCurrent(physical);
            if (!owns(physical, saved, expectedRevision)) return Optional.empty();
            var type = activeType(saved);
            if (!type.carriers().containsKey(state)) throw new IllegalArgumentException("Unknown custom block state");
            if (saved.state().equals(state) && matches(physical, saved) && matchesDefinition(type, saved))
                return Optional.of(instance(position, saved, type));
            return change(physical, type, saved, state, properties(saved, type));
        }

        @Override public Optional<Instance> update(Position position, long expectedRevision, Map<String, Value> patch) {
            active();
            var physical = loadedBlock(position);
            if (physical == null) return Optional.empty();
            var saved = readCurrent(physical);
            if (!owns(physical, saved, expectedRevision)) return Optional.empty();
            var type = activeType(saved);
            if (!compatible(Map.copyOf(patch), type.definition().defaults()))
                throw new IllegalArgumentException("Unknown custom block property or incompatible value type");
            var before = properties(saved, type);
            var next = new HashMap<>(before);
            next.putAll(patch);
            if (next.equals(before)) return Optional.of(instance(position, saved, type));
            var expectedCarrier = physical.getBlockData();
            if (!deciding.add(position)) return Optional.empty();
            String selected;
            try {
                selected = type.selector().select(new Instance(position, saved.type(), saved.state(), expectedRevision, next));
            } finally {
                deciding.remove(position);
            }
            if (selected == null || !type.carriers().containsKey(selected))
                throw new IllegalArgumentException("Block selector returned an undeclared state");
            if (!current(physical, type, saved, expectedCarrier)) return Optional.empty();
            return change(physical, type, saved, selected, next);
        }

        @Override public boolean projectModel(Position position, long expectedRevision, Optional<Model> preferred) {
            active();
            Objects.requireNonNull(preferred);
            var physical = loadedBlock(position);
            if (physical == null) return false;
            var saved = readCurrent(physical);
            if (!owns(physical, saved, expectedRevision)) return false;
            var type = activeType(saved);
            if (!matchesDefinition(type, saved) || blockEntityCarrier(physical.getType())) return false;
            var current = modelOverrides.get(position);
            if (preferred.isEmpty()) {
                if (current == null) return true;
                modelOverrides.remove(position);
            } else {
                var model = preferred.orElseThrow();
                if (current != null && current.model().equals(model)) return true;
                if (current == null && modelOverrides.size() >= 16384) return false;
                modelOverrides.put(position, new ModelOverride(this, model, System.currentTimeMillis()));
            }
            updateModel(physical, type, instance(position, saved, type), physical.getBlockData(), saved.stateSince());
            return true;
        }

        @Override public Collection<Position> loadedPositions(Set<ActionId> requested) {
            active();
            var owned = new HashSet<ActionId>();
            for (var id : requested) {
                var type = types.get(id);
                if (type != null && type.owner() == this) owned.add(id);
            }
            return PaperCustomBlocks.this.loadedPositions.positions(owned).stream()
                    .map(LoadedBlockPositions.Entry::position).toList();
        }

        @Override public boolean remove(Position position, long expectedRevision) {
            active();
            var physical = loadedBlock(position);
            if (physical == null) return false;
            var saved = readCurrent(physical);
            if (!owns(physical, saved, expectedRevision)) return false;
            var type = activeType(saved);
            var expectedCarrier = physical.getBlockData();
            var event = event(EventKind.REMOVE, instance(position, saved, type), null, null, null);
            if (!permit(type, event, null) || !current(physical, type, saved, expectedCarrier)) return false;
            physical.setType(Material.AIR, false);
            forget(physical, saved);
            observed(type, event);
            return true;
        }

        @Override public void close() {
            checkThread();
            if (!owners.remove(key, this)) return;
            modelOverrides.values().removeIf(override -> override.owner() == this);
            types.values().removeIf(type -> {
                if (type.owner() != this) return false;
                registry.remove(type.entry());
                type.definition().placementItem().ifPresent(item -> byPlacementItem.remove(item, type));
                catalogDirty = true;
                if (type.lifecycle() != NO_LIFECYCLE) lifecycleTypes--;
                if (useSound(type)) useSoundTypes--;
                pendingDefinitions.add(type.definition().id());
                return true;
            });
        }

        private boolean owns(Block physical, Saved saved, long revision) {
            return saved != null && saved.plugin().equals(key) && saved.revision() == revision
                    && activeType(saved) != null && hasCarrier(physical, saved);
        }

        private void active() {
            checkThread();
            if (owners.get(key) != this) throw new IllegalStateException("Custom block owner is closed");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void chunkLoaded(ChunkLoadEvent event) {
        if (Thread.currentThread() != thread) return;
        loadModels(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void chunkUnloaded(ChunkUnloadEvent event) {
        if (Thread.currentThread() != thread) return;
        var chunk = event.getChunk();
        var affected = pendingDestructions.remove(new DestructionChunk(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ()));
        // The native change already happened. Finish it against the chunk that is about to be saved.
        if (affected != null && event.isSaveChunk()) finishDestructions(chunk, affected);
        if (lifecycleTypes > 0 || !nativeBlocks.isEmpty()) chunkUnloading(chunk, event.isSaveChunk());
        if (!modelOverrides.isEmpty()) forEachSaved(chunk, (block, saved) -> modelOverrides.remove(position(block)));
        loadedPositions.unload(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        models.unload(chunk);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void worldUnloaded(WorldUnloadEvent event) {
        if (Thread.currentThread() != thread) return;
        var id = event.getWorld().getUID();
        modelOverrides.keySet().removeIf(position -> position.world().equals(id));
        loadedPositions.unload(id);
        nativeBlocks.keySet().removeIf(position -> position.world().equals(id));
        pendingNativeChecks.removeIf(position -> position.world().equals(id));
        models.unload(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void placeFromItem(BlockPlaceEvent event) {
        if (Thread.currentThread() != thread || byPlacementItem.isEmpty() || !event.canBuild()) return;
        if (!items.marked(event.getItemInHand())) return;
        var item = items.registeredType(event.getItemInHand()).orElse(null);
        var type = byPlacementItem.get(item);
        if (type == null || registry.find(item).filter(entry -> entry.owner().equals(type.owner().key)).isEmpty()) return;
        var block = event.getBlockPlaced();
        var state = placementState(type, block.getBlockData());
        if (event instanceof BlockMultiPlaceEvent || state == null) {
            event.setCancelled(true);
            return;
        }
        var proposed = new Instance(position(block), type.definition().id(), state, 1, type.definition().defaults());
        var notice = event(EventKind.PLACE, proposed, null, event.getPlayer().getUniqueId(), position(event.getBlockAgainst()));
        var prior = read(block);
        if (!permit(type, notice, null)) event.setCancelled(true);
        else pendingPlacements.put(event, new Placement(type, prior, notice));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void placedFromItem(BlockPlaceEvent event) {
        if (Thread.currentThread() != thread) return;
        var placement = pendingPlacements.remove(event);
        if (placement == null || event.isCancelled() || !event.canBuild()) return;
        Bukkit.getScheduler().runTask(host, () -> {
            var instance = placement.event().block();
            var block = loadedBlock(instance.position());
            var type = placement.type();
            var carrier = type.carriers().get(instance.state());
            if (event.isCancelled() || !event.canBuild() || block == null
                    || !carrier.equals(block.getBlockData()) || !Objects.equals(placement.prior(), read(block))) return;
            long stateSince = System.currentTimeMillis();
            // The native placement already spent the stack. Persist the approved snapshot even if
            // its owner updated or released the definition while the event was being delivered.
            persist(block, type, instance, carrier, stateSince);
            indexPlacement(instance, placement.prior());
            if (types.get(instance.type()) == type) updateModel(block, type, instance, carrier, stateSince);
            else restorePresentation(block, read(block), false);
            if (owners.get(type.owner().key) == type.owner()) observed(type, placement.event());
        });
    }

    private static String placementState(Type type, BlockData data) {
        var base = type.definition().defaultState();
        if (type.carriers().get(base).equals(data)) return base;
        return type.carriers().entrySet().stream().filter(entry -> entry.getValue().equals(data))
                .map(Map.Entry::getKey).min(String::compareTo).orElse(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void startBreaking(BlockDamageEvent event) {
        admit(event, event.getBlock(), EventKind.BREAK_START, event.getPlayer().getUniqueId(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void startedBreaking(BlockDamageEvent event) {
        if (lifecycleTypes > 0 && Thread.currentThread() == thread)
            observeNative(nativeBlock(event.getBlock(), EventKind.BREAK_START, event.getPlayer().getUniqueId(), null));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent event) {
        if (Thread.currentThread() != thread) return;
        if (!permitNative(nativeBlock(event.getBlock(), EventKind.BREAK, event.getPlayer().getUniqueId(), null), Action.BREAK))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        if (Thread.currentThread() != thread) return;
        var target = nativeBlock(event.getBlock(), EventKind.BREAK, event.getPlayer().getUniqueId(), null);
        if (target != null) confirmDestroyed(List.of(target));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (Thread.currentThread() == thread && !permitNative(interaction(event), CustomBlocks.Action.INTERACT))
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void interacted(PlayerInteractEvent event) {
        if ((lifecycleTypes > 0 || useSoundTypes > 0) && Thread.currentThread() == thread
                && event.useInteractedBlock() != org.bukkit.event.Event.Result.DENY)
            observeNative(interaction(event));
    }

    private NativeBlock interaction(PlayerInteractEvent event) {
        var target = nativeBlock(event.getClickedBlock(), EventKind.INTERACT, event.getPlayer().getUniqueId(), null);
        if (target == null || target.event() == null
                || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return target;
        var local = event.getClickedPosition();
        if (local == null || !event.getBlockFace().isCartesian()) return target;
        var point = new Visuals.Vec(local.getX(), local.getY(), local.getZ());
        var region = target.type().definition().behavior().regions().stream()
                .filter(area -> area.contains(point)).findFirst().map(Region::id);
        var hand = event.getHand() == EquipmentSlot.OFF_HAND ? Hand.OFF : Hand.MAIN;
        var hit = new Hit(point, Face.valueOf(event.getBlockFace().name()), hand, region);
        var before = target.event();
        return new NativeBlock(target.block(), target.saved(), target.type(), new BlockEvent(
                before.kind(), before.block(), before.after(), before.actor(), before.source(), Optional.of(hit)));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void projectile(ProjectileHitEvent event) {
        admit(event, event.getHitBlock(), EventKind.PROJECTILE_HIT, event.getEntity().getUniqueId(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void projectileHit(ProjectileHitEvent event) {
        if (lifecycleTypes > 0 && Thread.currentThread() == thread)
            observeNative(nativeBlock(event.getHitBlock(), EventKind.PROJECTILE_HIT, event.getEntity().getUniqueId(), null));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void physics(BlockPhysicsEvent event) {
        if (lifecycleTypes > 0)
            admit(event, event.getBlock(), EventKind.ENVIRONMENT, null, position(event.getSourceBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void physicsAdmitted(BlockPhysicsEvent event) {
        if (Thread.currentThread() != thread) return;
        prioritizeNativeCheck(event.getBlock());
        if (lifecycleTypes > 0)
            observeNative(nativeBlock(event.getBlock(), EventKind.ENVIRONMENT, null, position(event.getSourceBlock())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void redstoneChanged(BlockRedstoneEvent event) {
        if (Thread.currentThread() == thread && event.getOldCurrent() != event.getNewCurrent())
            prioritizeNativeCheck(event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(EntityExplodeEvent event) {
        if (Thread.currentThread() == thread)
            vetoExplosion(event.blockList(), event.getEntity().getUniqueId(), position(event.getLocation().getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(BlockExplodeEvent event) {
        if (Thread.currentThread() == thread) vetoExplosion(event.blockList(), null, position(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void exploded(EntityExplodeEvent event) {
        if (Thread.currentThread() == thread)
            explosionOutcome(event.blockList(), event.getEntity().getUniqueId(), position(event.getLocation().getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void exploded(BlockExplodeEvent event) {
        if (Thread.currentThread() == thread) explosionOutcome(event.blockList(), null, position(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fading(BlockFadeEvent event) {
        if (event.getBlock().getType() != event.getNewState().getType())
            admit(event, event.getBlock(), EventKind.NATIVE_REPLACEMENT, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void faded(BlockFadeEvent event) {
        if (event.getBlock().getType() != event.getNewState().getType()) confirmReplacement(event.getBlock(), null, null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void forming(BlockFormEvent event) {
        if (event.getBlock().getType() != event.getNewState().getType())
            admit(event, event.getBlock(), EventKind.NATIVE_REPLACEMENT, formingActor(event), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void formed(BlockFormEvent event) {
        if (event.getBlock().getType() != event.getNewState().getType())
            confirmReplacement(event.getBlock(), formingActor(event), null);
    }

    private static UUID formingActor(BlockFormEvent event) {
        return event instanceof EntityBlockFormEvent entity ? entity.getEntity().getUniqueId() : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void entityChangingBlock(EntityChangeBlockEvent event) {
        if (event.getBlock().getType() != event.getTo())
            admit(event, event.getBlock(), EventKind.NATIVE_REPLACEMENT, event.getEntity().getUniqueId(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void entityChangedBlock(EntityChangeBlockEvent event) {
        if (event.getBlock().getType() != event.getTo())
            confirmReplacement(event.getBlock(), event.getEntity().getUniqueId(), null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void burning(BlockBurnEvent event) {
        var cause = event.getIgnitingBlock();
        admit(event, event.getBlock(), EventKind.NATIVE_REPLACEMENT, null, cause == null ? null : position(cause));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void burnt(BlockBurnEvent event) {
        confirmReplacement(event.getBlock(), null, event.getIgnitingBlock());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void decaying(LeavesDecayEvent event) {
        admit(event, event.getBlock(), EventKind.NATIVE_REPLACEMENT, null, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void decayed(LeavesDecayEvent event) {
        confirmReplacement(event.getBlock(), null, null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent event) {
        if (Thread.currentThread() == thread && event.getBlocks().stream().anyMatch(this::hasCarrier))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent event) {
        if (Thread.currentThread() == thread && event.getBlocks().stream().anyMatch(this::hasCarrier))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void liquid(BlockFromToEvent event) {
        if (Thread.currentThread() == thread && hasCarrier(event.getToBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void emptyBucket(PlayerBucketEmptyEvent event) {
        bucket(event, Material.WATER_BUCKET, true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fillBucket(PlayerBucketFillEvent event) {
        bucket(event, Material.BUCKET, false);
    }

    private void bucket(PlayerBucketEvent event, Material bucket, boolean waterlogged) {
        if (Thread.currentThread() != thread) return;
        var block = event.getBlock();
        var saved = readCurrent(block);
        if (saved == null || !hasCarrier(block, saved)) return;
        var type = activeType(saved);
        if (event.getBucket() != bucket || nativeSource(type, saved) == null
                || !permitBucket(event, block, type, saved, waterlogged)) {
            event.setCancelled(true);
            return;
        }
        prioritizeNativeCheck(block);
    }

    private boolean permitBucket(PlayerBucketEvent bucket, Block block, Type type, Saved saved, boolean waterlogged) {
        var carrier = block.getBlockData();
        if (!(carrier instanceof Waterlogged water) || water.isWaterlogged() == waterlogged
                || !carrier.equals(type.carriers().get(saved.state()))) return false;
        var resultingCarrier = (Waterlogged) water.clone();
        resultingCarrier.setWaterlogged(waterlogged);
        var state = type.nativeGroups().get(saved.state()).get(resultingCarrier);
        if (state == null) return false;
        var pos = position(block);
        var before = instance(pos, saved, type);
        var after = new Instance(pos, saved.type(), state, Math.incrementExact(saved.revision()), before.properties());
        var event = event(EventKind.ENVIRONMENT, before, after, bucket.getPlayer().getUniqueId(), null);
        return permit(type, event, null) && current(block, type, saved, carrier);
    }

    private static BlockEvent event(EventKind kind, Instance block, Instance after, UUID actor, Position source) {
        return new BlockEvent(kind, block, Optional.ofNullable(after), Optional.ofNullable(actor), Optional.ofNullable(source));
    }

    private boolean permit(Type type, BlockEvent event, Action legacy) {
        if (legacy != null) {
            try {
                UUID legacyPlayer = legacy == Action.EXPLOSION ? null : event.actor().orElse(null);
                if (!type.policy().allow(new Interaction(event.block(), legacy, legacyPlayer))) return false;
            } catch (RuntimeException error) {
                host.getLogger().log(Level.WARNING, "Custom block policy failed for " + event.block().type(), error);
                return false;
            }
        }
        var position = event.block().position();
        if (type.lifecycle() == NO_LIFECYCLE) return !deciding.contains(position);
        if (!deciding.add(position)) return false;
        try {
            return type.lifecycle().allow(event);
        } catch (RuntimeException error) {
            host.getLogger().log(Level.WARNING, "Custom block policy failed for " + event.block().type(), error);
            return false;
        } finally {
            deciding.remove(position);
        }
    }

    private void observed(Type type, BlockEvent event) {
        playSound(type, event);
        if (type.lifecycle() == NO_LIFECYCLE) return;
        try {
            type.lifecycle().observed(event);
        } catch (RuntimeException error) {
            host.getLogger().log(Level.WARNING, "Custom block observer failed for " + event.block().type(), error);
        }
    }

    private static boolean useSound(Type type) {
        return type.definition().behavior().sounds().containsKey(SoundAction.USE);
    }

    private static void playSound(Type type, BlockEvent event) {
        var sounds = type.definition().behavior().sounds();
        if (sounds.isEmpty()) return;
        var cue = switch (event.kind()) {
            case PLACE -> sounds.get(SoundAction.PLACE);
            case BREAK -> sounds.get(SoundAction.BREAK);
            case INTERACT -> event.hit().filter(hit -> hit.hand() == Hand.MAIN)
                    .map(hit -> sounds.get(SoundAction.USE)).orElse(null);
            default -> null;
        };
        if (cue == null) return;
        var position = event.block().position();
        var world = Bukkit.getWorld(position.world());
        if (world != null) world.playSound(new Location(world, position.x() + .5, position.y() + .5, position.z() + .5),
                cue.sound().value(), SoundCategory.BLOCKS, cue.volume(), cue.pitch());
    }

    private Optional<Instance> change(Block block, Type type, Saved saved, String state, Map<String, Value> properties) {
        var position = position(block);
        var before = instance(position, saved, type);
        var after = new Instance(position, saved.type(), state, Math.incrementExact(saved.revision()), properties);
        var expectedCarrier = block.getBlockData();
        var event = event(EventKind.STATE_CHANGE, before, after, null, null);
        if (!permit(type, event, null) || !current(block, type, saved, expectedCarrier)) return Optional.empty();
        long stateSince = saved.state().equals(state) ? saved.stateSince() : System.currentTimeMillis();
        write(block, type, after, saved, stateSince);
        observed(type, event);
        return Optional.of(after);
    }

    private boolean current(Block block, Type type, Saved saved, BlockData expectedCarrier) {
        return activeType(saved) == type && loadedBlock(position(block)) != null
                && saved.equals(read(block)) && expectedCarrier.equals(block.getBlockData());
    }

    private NativeBlock nativeBlock(Block block, EventKind kind, UUID actor, Position source) {
        if (block == null) return null;
        var saved = readCurrent(block);
        if (saved == null || !hasCarrier(block, saved)) return null;
        var type = activeType(saved);
        var event = type == null ? null : event(kind, instance(position(block), saved, type), null, actor, source);
        return new NativeBlock(block, saved, type, event);
    }

    private boolean permitNative(NativeBlock target, Action legacy) {
        return target == null || target.event() == null || permit(target.type(), target.event(), legacy);
    }

    private void observeNative(NativeBlock target) {
        if (target != null && target.event() != null) observed(target.type(), target.event());
    }

    private void admit(Cancellable bukkit, Block block, EventKind kind, UUID actor, Position source) {
        if (lifecycleTypes > 0 && Thread.currentThread() == thread
                && !permitNative(nativeBlock(block, kind, actor, source), null))
            bukkit.setCancelled(true);
    }

    private void vetoExplosion(List<Block> blocks, UUID actor, Position source) {
        blocks.removeIf(block -> !permitNative(nativeBlock(block, EventKind.EXPLOSION, actor, source), Action.EXPLOSION));
    }

    private void explosionOutcome(List<Block> blocks, UUID actor, Position source) {
        var affected = new ArrayList<NativeBlock>();
        for (var block : blocks) {
            var target = nativeBlock(block, EventKind.EXPLOSION, actor, source);
            if (target != null) affected.add(target);
        }
        confirmDestroyed(affected);
    }

    private void confirmReplacement(Block block, UUID actor, Block cause) {
        if (Thread.currentThread() != thread) return;
        var target = nativeBlock(block, EventKind.NATIVE_REPLACEMENT, actor, cause == null ? null : position(cause));
        if (target != null) confirmDestroyed(List.of(target));
    }

    private void confirmDestroyed(List<NativeBlock> affected) {
        if (affected.isEmpty()) return;
        for (var target : affected) {
            var block = target.block();
            var chunk = new DestructionChunk(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4);
            pendingDestructions.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(target);
        }
        if (!destructionScheduled) {
            destructionScheduled = true;
            Bukkit.getScheduler().runTask(host, this::finishDestructions);
        }
    }

    private void finishDestructions() {
        var affected = pendingDestructions;
        pendingDestructions = new LinkedHashMap<>();
        destructionScheduled = false;
        for (var entry : affected.entrySet()) {
            var chunk = entry.getKey();
            var world = Bukkit.getWorld(chunk.world());
            if (world != null && world.isChunkLoaded(chunk.x(), chunk.z()))
                finishDestructions(world.getChunkAt(chunk.x(), chunk.z()), entry.getValue());
        }
    }

    private void finishDestructions(Chunk chunk, List<NativeBlock> affected) {
        var data = chunk.getPersistentDataContainer();
        for (var target : affected) {
            var block = target.block();
            var saved = target.saved();
            if (!saved.equals(read(block, data)) || hasCarrier(block, saved)) continue;
            forget(block, saved, data);
            if (target.type() == activeType(saved)) observeNative(target);
        }
    }

    private void chunkUnloading(Chunk chunk, boolean save) {
        var data = chunk.getPersistentDataContainer();
        forEachSaved(chunk, (block, saved) -> {
            var position = position(block);
            nativeBlocks.remove(position);
            pendingNativeChecks.remove(position);
            var type = activeType(saved);
            if (save && nativeSource(type, saved) != null) {
                var actual = block.getBlockData();
                var next = type.nativeGroups().get(saved.state()).get(actual);
                if (next != null && !next.equals(saved.state())) {
                    // Finish the physical transition in the outgoing chunk before reporting its unload.
                    saved = commitNativeChange(block, position, saved, type, actual, next, data, false);
                    type = saved == null ? null : activeType(saved);
                }
            }
            if (type != null && type.lifecycle() != NO_LIFECYCLE && matches(block, saved))
                observed(type, event(EventKind.CHUNK_UNLOAD, instance(position, saved, type),
                    null, null, null));
            nativeBlocks.remove(position);
            pendingNativeChecks.remove(position);
        });
    }

    private boolean hasCarrier(Block block) {
        var saved = readCurrent(block);
        return saved != null && hasCarrier(block, saved);
    }

    private boolean hasCarrier(Block block, Saved saved) {
        if (matches(block, saved)) return true;
        var source = nativeSource(activeType(saved), saved);
        return source != null && source.getMaterial() == block.getType();
    }

    private Type activeType(Saved saved) {
        var type = types.get(saved.type());
        return type != null && type.owner().key.equals(saved.plugin()) && type.carriers().containsKey(saved.state())
                && compatible(saved.properties(), type.definition().defaults())
                ? type : null;
    }

    private void write(Block block, Type type, Instance valueToWrite, Saved previous, long stateSince) {
        var carrier = type.carriers().get(valueToWrite.state());
        var old = block.getBlockData();
        boolean changed = !old.equals(carrier);
        if (changed) block.setBlockData(carrier, false);
        try {
            persist(block, type, valueToWrite, carrier, stateSince);
        } catch (RuntimeException failure) {
            if (changed) block.setBlockData(old, false);
            throw failure;
        }
        if (previous == null || !previous.type().equals(valueToWrite.type()))
            indexPlacement(valueToWrite, previous);
        updateModel(block, type, valueToWrite, carrier, stateSince);
    }

    private void indexPlacement(Instance next, Saved previous) {
        if (previous != null && !previous.type().equals(next.type()))
            loadedPositions.remove(previous.type(), next.position());
        loadedPositions.add(next.type(), next.position());
    }

    private void persist(Block block, Type type, Instance valueToWrite, BlockData carrier, long stateSince) {
        persist(block, block.getChunk().getPersistentDataContainer(), type, valueToWrite, carrier, stateSince);
    }

    private void persist(Block block, PersistentDataContainer data, Type type, Instance valueToWrite,
                         BlockData carrier, long stateSince) {
        var properties = valueToWrite.properties();
        String value = String.join("\n", type.owner().key, valueToWrite.type().value(), valueToWrite.state(),
                Long.toString(valueToWrite.revision()), carrier.getAsString(),
                properties.isEmpty() ? "" : BlockPropertyData.encode(properties), Long.toString(stateSince));
        data.set(key(block), PersistentDataType.STRING, value);
    }

    private void updateModel(Block block, Type type, Instance valueToWrite, BlockData carrier, long stateSince) {
        if (type.nativeGroups().containsKey(valueToWrite.state())) nativeBlocks.putLast(valueToWrite.position(), carrier);
        else nativeBlocks.remove(valueToWrite.position());
        publishModel(block, type, valueToWrite.state(), carrier.getAsString(), stateSince);
    }

    private void publishModel(Block block, Type type, String state, String carrier, long stateSince) {
        var override = modelOverrides.get(position(block));
        if (override != null && override.owner() == type.owner()) {
            models.set(block, carrier, override.model(), override.since());
        } else {
            models.set(block, carrier, type.definition().models().get(state), stateSince);
        }
    }

    private Saved read(Block block) {
        return read(block, block.getChunk().getPersistentDataContainer());
    }

    private Saved read(Block block, PersistentDataContainer data) {
        return decode(data.get(key(block), PersistentDataType.STRING));
    }

    private Saved readCurrent(Block block) {
        var saved = read(block);
        if (saved == null || nativeBlocks.isEmpty()) return saved;
        var pos = position(block);
        var last = nativeBlocks.get(pos);
        if (last == null) return saved;
        var actual = block.getBlockData();
        return last.equals(actual) ? saved : reconcileNative(block, pos, saved, activeType(saved), actual);
    }

    private void refreshNativeBlocks() {
        int budget = Math.min(NATIVE_CHECKS_PER_REFRESH, (nativeBlocks.size() + 1) / 2);
        for (int i = 0; i < budget; i++) {
            var next = nativeBlocks.pollFirstEntry();
            if (next == null) break;
            pendingNativeChecks.remove(next.getKey());
            checkNativeBlock(next.getKey(), next.getValue());
        }
    }

    private void prioritizeNativeCheck(Block block) {
        if (nativeBlocks.isEmpty() || pendingNativeChecks.size() >= NATIVE_CHECKS_PER_REFRESH) return;
        var position = position(block);
        if (nativeBlocks.containsKey(position)) pendingNativeChecks.add(position);
    }

    private void flushNativeChecks() {
        if (pendingNativeChecks.isEmpty()) return;
        // Bukkit callbacks may run during reconciliation. Their changes belong to the next tick.
        var pending = pendingNativeChecks;
        pendingNativeChecks = new LinkedHashSet<>();
        for (var position : pending) {
            var last = nativeBlocks.remove(position);
            if (last != null) checkNativeBlock(position, last);
        }
    }

    private void checkNativeBlock(Position position, BlockData last) {
        var block = loadedBlock(position);
        if (block == null) return;
        var actual = block.getBlockData();
        if (last.equals(actual)) {
            nativeBlocks.putLast(position, last);
            return;
        }
        var saved = read(block);
        if (saved != null) reconcileNative(block, position, saved, activeType(saved), actual);
        else models.set(block, null, null, 0);
    }

    private Saved reconcileNative(Block block, Position pos, Saved saved, Type type, BlockData actual) {
        var source = nativeSource(type, saved);
        if (source == null) return saved;
        if (source.equals(actual)) {
            updateModel(block, type, instance(pos, saved, type), actual, saved.stateSince());
            return saved;
        }
        var next = type.nativeGroups().get(saved.state()).get(actual);
        if (next == null) {
            // Direct edits may temporarily substitute a different material before restoring this slot.
            nativeBlocks.putLast(pos, actual);
            models.set(block, null, null, 0);
            return saved;
        }
        return commitNativeChange(block, pos, saved, type, actual, next,
                block.getChunk().getPersistentDataContainer(), true);
    }

    private Saved commitNativeChange(Block block, Position pos, Saved saved, Type type, BlockData actual,
                                     String next, PersistentDataContainer data, boolean publish) {
        var before = instance(pos, saved, type);
        var after = new Instance(pos, saved.type(), next, Math.incrementExact(saved.revision()), before.properties());
        long stateSince = System.currentTimeMillis();
        persist(block, data, type, after, actual, stateSince);
        if (publish) updateModel(block, type, after, actual, stateSince);
        observed(type, event(EventKind.NATIVE_STATE_CHANGE, before, after, null, null));
        return read(block, data);
    }

    private static BlockData nativeSource(Type type, Saved saved) {
        if (type == null || !type.nativeGroups().containsKey(saved.state())) return null;
        return matchesDefinition(type, saved) ? type.carriers().get(saved.state()) : null;
    }

    private static boolean matchesDefinition(Type type, Saved saved) {
        return type.carriers().get(saved.state()).getAsString().equals(saved.carrier());
    }

    private static boolean usesPresentation(Type type) {
        return !type.definition().models().isEmpty() || !type.nativeGroups().isEmpty();
    }

    private static Map<String, Map<BlockData, String>> nativeGroups(Definition definition, Map<String, BlockData> carriers) {
        var groups = new HashMap<String, Map<BlockData, String>>();
        for (var group : definition.nativeStateGroups()) {
            var byCarrier = new HashMap<BlockData, String>();
            var material = carriers.get(group.iterator().next()).getMaterial();
            for (var state : group) {
                var data = carriers.get(state);
                if (data.getMaterial() != material || byCarrier.put(data, state) != null)
                    throw new IllegalArgumentException("A native state group requires distinct carriers of the same material");
            }
            var choices = Map.copyOf(byCarrier);
            group.forEach(state -> groups.put(state, choices));
        }
        return Map.copyOf(groups);
    }

    private static Saved decode(String value) {
        if (value == null || value.length() > 22_000) return null;
        var fields = value.split("\n", -1);
        if (fields.length < 5 || fields.length > 7) return null;
        try {
            long revision = Long.parseLong(fields[3]);
            long stateSince = fields.length == 7 ? Long.parseLong(fields[6]) : 0;
            if (revision < 1 || stateSince < 0) return null;
            return new Saved(fields[0], new ActionId(fields[1]), fields[2], revision, fields[4],
                    fields.length == 5 || fields[5].isEmpty() ? Map.of() : BlockPropertyData.decode(fields[5]), stateSince);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private static boolean matches(Block block, Saved state) {
        return block.getBlockData().getAsString().equals(state.carrier());
    }

    private void forget(Block block, Saved saved) {
        forget(block, saved, block.getChunk().getPersistentDataContainer());
    }

    private void forget(Block block, Saved saved, PersistentDataContainer data) {
        var position = position(block);
        modelOverrides.remove(position);
        if (!nativeBlocks.isEmpty()) nativeBlocks.remove(position);
        pendingNativeChecks.remove(position);
        data.remove(key(block));
        loadedPositions.remove(saved.type(), position);
        models.set(block, null, null, 0);
    }

    private void loadModels(Chunk chunk) {
        forEachSaved(chunk, (block, saved) -> {
            loadedPositions.add(saved.type(), position(block));
            restorePresentation(block, saved, true);
        });
        loadedPositions.indexed(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
    }

    private void restorePresentation(Block block, Saved saved, boolean notify) {
        var position = position(block);
        nativeBlocks.remove(position);
        var type = activeType(saved);
        if (type != null && type.nativeGroups().containsKey(saved.state())) {
            saved = reconcileNative(block, position, saved, type, block.getBlockData());
            if (saved == null) return;
            type = activeType(saved);
        }
        boolean active = type != null && matches(block, saved);
        if (active && matchesDefinition(type, saved)) {
            publishModel(block, type, saved.state(), saved.carrier(), saved.stateSince());
        } else {
            modelOverrides.remove(position);
            models.set(block, null, null, 0);
        }
        if (active && notify && type.lifecycle() != NO_LIFECYCLE)
            observed(type, event(EventKind.CHUNK_LOAD, instance(position, saved, type), null, null, null));
    }

    private void forEachSaved(Chunk chunk, BiConsumer<Block, Saved> visitor) {
        var data = chunk.getPersistentDataContainer();
        String namespace = new NamespacedKey(host, "content").getNamespace();
        for (var key : data.getKeys()) {
            if (!key.getNamespace().equals(namespace) || !key.getKey().startsWith("content/")) continue;
            var fields = key.getKey().split("/", -1);
            if (fields.length != 4) continue;
            int x, y, z;
            try {
                x = Integer.parseInt(fields[1]);
                y = Integer.parseInt(fields[2]);
                z = Integer.parseInt(fields[3]);
            } catch (NumberFormatException malformed) { continue; }
            if (x < 0 || x > 15 || z < 0 || z > 15 || y < chunk.getWorld().getMinHeight()
                    || y >= chunk.getWorld().getMaxHeight()) continue;
            var block = chunk.getBlock(x, y, z);
            var saved = decode(data.get(key, PersistentDataType.STRING));
            if (saved != null) visitor.accept(block, saved);
        }
    }

    private static boolean compatible(Map<String, Value> values, Map<String, Value> schema) {
        return values.entrySet().stream().allMatch(entry -> {
            var expected = schema.get(entry.getKey());
            return expected != null && expected.getClass() == entry.getValue().getClass();
        });
    }

    private static Map<String, Value> properties(Saved saved, Type type) {
        var result = new HashMap<>(type.definition().defaults());
        result.putAll(saved.properties());
        return result;
    }

    private static Instance instance(Position position, Saved saved, Type type) {
        return new Instance(position, saved.type(), saved.state(), saved.revision(), properties(saved, type));
    }

    private static boolean blockEntityCarrier(Material material) {
        return org.bukkit.block.TileState.class.isAssignableFrom(material.createBlockData().createBlockState().getClass());
    }

    private NamespacedKey key(Block block) {
        return new NamespacedKey(host, "content/" + (block.getX() & 15) + '/' + block.getY() + '/' + (block.getZ() & 15));
    }

    private static Position position(Block block) {
        return new Position(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private static Block loadedBlock(Position position) {
        var world = Bukkit.getWorld(position.world());
        if (world == null || Math.abs((long) position.x()) >= 30_000_000 || Math.abs((long) position.z()) >= 30_000_000
                || position.y() < world.getMinHeight() || position.y() >= world.getMaxHeight()
                || !world.isChunkLoaded(position.x() >> 4, position.z() >> 4)) return null;
        return world.getBlockAt(position.x(), position.y(), position.z());
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }
}
