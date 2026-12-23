package dev.expertbridge.paper;

import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.core.BlockModelCodec;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Publishes chunk-local snapshots and slot deltas through the existing leased world transport. */
final class PaperBlockModels implements AutoCloseable {
    private static final int LEASE_MS = 15000;
    private static final int RENEW_MS = 5000;
    private static final int REENTRY_GRACE_MS = 4000;
    private static final int LEASE_BATCH_SIZE = 32;
    // At most 128 full clips fit in a recoverable world snapshot, even at the frame limit per clip.
    private static final int SLOTS_PER_SCENE = 128;
    private record ChunkKey(UUID world, long position) {}
    private record Address(Scene scene, int index) {}
    private record Source(String carrier, CustomBlocks.Model model, long stateSince) {}
    private record Slot(Source source, WorldVisuals.Display plain, WorldVisuals.Display animated,
                        WorldVisuals.Display detailed, WorldVisuals.Display animatedDetailed) {
        WorldVisuals.Display select(boolean motion, boolean details) {
            if (details) return motion ? animatedDetailed : detailed;
            return motion ? animated : plain;
        }
    }
    private record Watch(long revision, long renewAt, boolean animated, boolean detailed) {
        Watch renew(long now) { return new Watch(revision, now + RENEW_MS, animated, detailed); }
        Watch retry() { return new Watch(-1, renewAt, animated, detailed); }
    }
    private record Viewer(Player player, UUID id, boolean animated, boolean detailed) {}

    private static final class ChunkModels {
        private final World world;
        private final String dimension;
        private final Map<Integer, Address> addresses = new HashMap<>();
        private final Set<Scene> scenes = new LinkedHashSet<>();
        private final LinkedHashSet<Scene> available = new LinkedHashSet<>();
        private final Map<UUID, Long> leftAt = new HashMap<>();

        private ChunkModels(World world) {
            this.world = world;
            dimension = world.getKey().toString();
        }

        private Address reserve(int cell) {
            if (available.isEmpty()) {
                var scene = new Scene();
                scenes.add(scene);
                available.add(scene);
            }
            var scene = available.getFirst();
            int index = scene.used.nextClearBit(0);
            scene.used.set(index);
            if (scene.used.cardinality() == SLOTS_PER_SCENE) available.remove(scene);
            var address = new Address(scene, index);
            addresses.put(cell, address);
            return address;
        }

        private void release(int cell, Address address) {
            addresses.remove(cell);
            var scene = address.scene();
            scene.used.clear(address.index());
            if (scene.used.isEmpty()) {
                scenes.remove(scene);
                available.remove(scene);
            } else available.add(scene);
        }
    }

    private static final class Scene {
        private final UUID id = UUID.randomUUID();
        private final UUID[] ids = new UUID[SLOTS_PER_SCENE];
        private final Slot[] slots = new Slot[SLOTS_PER_SCENE];
        private final long[] versions = new long[SLOTS_PER_SCENE];
        private final BitSet used = new BitSet(SLOTS_PER_SCENE);
        private final Map<UUID, Watch> watching = new HashMap<>();
        private long revision;

        private UUID id(int index) {
            if (ids[index] == null)
                ids[index] = UUID.nameUUIDFromBytes((id + "/" + index).getBytes(StandardCharsets.UTF_8));
            return ids[index];
        }

        private WorldVisuals.Frame frame(String dimension, Watch previous, boolean animated, boolean detailed) {
            boolean replace = previous == null || previous.revision() < 0
                    || previous.animated() != animated || previous.detailed() != detailed;
            var upserts = new ArrayList<WorldVisuals.Display>();
            var removals = new ArrayList<UUID>();
            for (int i = 0; i < slots.length; i++) {
                if (!replace && versions[i] <= previous.revision()) continue;
                if (slots[i] != null) upserts.add(slots[i].select(animated, detailed));
                else if (!replace) removals.add(id(i));
            }
            return new WorldVisuals.Frame(id, 1, revision, dimension,
                    replace, List.of(), upserts, removals, LEASE_MS);
        }
    }

    private final WorldVisuals world;
    private final Map<ChunkKey, ChunkModels> chunks = new HashMap<>();
    private final Set<ChunkKey> changedChunks = new HashSet<>();
    private final Map<UUID, Scene> byId = new HashMap<>();
    private final Subscription failure;

    PaperBlockModels(WorldVisuals world) {
        this.world = world;
        failure = world.onFailure(event -> {
            var scene = byId.get(event.scope());
            if (scene != null) scene.watching.computeIfPresent(event.viewer(), (id, watch) -> watch.retry());
        });
    }

    void set(Block block, String carrier, CustomBlocks.Model model, long stateSince) {
        int cell = (block.getY() << 8) | ((block.getX() & 15) << 4) | (block.getZ() & 15);
        var dimension = block.getWorld();
        var key = new ChunkKey(dimension.getUID(), chunkKey(block.getX() >> 4, block.getZ() >> 4));
        var chunk = chunks.get(key);
        if (chunk == null) {
            if (model == null) return;
            chunk = new ChunkModels(dimension);
            chunks.put(key, chunk);
        }
        var address = chunk.addresses.get(cell);
        if (address == null) {
            if (model == null) return;
            address = chunk.reserve(cell);
            byId.putIfAbsent(address.scene().id, address.scene());
        }
        var scene = address.scene();
        int index = address.index();
        var previous = scene.slots[index];
        if (model == null) {
            if (previous == null) return;
            scene.slots[index] = null;
            chunk.release(cell, address);
            if (scene.used.isEmpty()) {
                clear(scene);
                if (chunk.scenes.isEmpty()) {
                    chunks.remove(key);
                    changedChunks.remove(key);
                }
                return;
            }
        } else {
            var source = new Source(carrier, model, stateSince);
            if (previous != null && source.equals(previous.source())) return;
            long start = model.animation().map(clip -> animationStart(clip, stateSince)).orElse(0L);
            var presentation = new BlockModelCodec.Presentation(carrier, model, start);
            var at = new Visuals.Vec(block.getX() + .5, block.getY() + .5, block.getZ() + .5);
            var id = scene.id(index);
            var plain = display(id, at, presentation, false, false);
            var animated = model.animation().isEmpty() ? plain : display(id, at, presentation, true, false);
            var detailed = model.details().isEmpty() ? plain : display(id, at, presentation, false, true);
            var animatedDetailed = detailed == plain ? animated : animated == plain ? detailed
                    : display(id, at, presentation, true, true);
            scene.slots[index] = new Slot(source, plain, animated, detailed, animatedDetailed);
        }
        scene.versions[index] = ++scene.revision;
        changedChunks.add(key);
    }

    private static WorldVisuals.Display display(UUID id, Visuals.Vec at, BlockModelCodec.Presentation presentation,
                                                boolean animated, boolean detailed) {
        return new WorldVisuals.Display(id, BlockModelCodec.encode(presentation, animated, detailed), at, 0, 0, false);
    }

    private long animationStart(CustomBlocks.Animation clip, long stateSince) {
        long age = Math.max(0, System.currentTimeMillis() - stateSince);
        int duration = clip.durationMillis();
        long offset = clip.loop() ? age % duration : Math.min(age, duration);
        return world.serverTickMillis() - offset;
    }

    void unload(Chunk chunk) {
        var key = new ChunkKey(chunk.getWorld().getUID(), chunkKey(chunk.getX(), chunk.getZ()));
        changedChunks.remove(key);
        var removed = chunks.remove(key);
        if (removed != null) removed.scenes.forEach(this::clear);
    }

    void unload(UUID dimension) {
        var iterator = chunks.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!entry.getKey().world().equals(dimension)) continue;
            changedChunks.remove(entry.getKey());
            entry.getValue().scenes.forEach(this::clear);
            iterator.remove();
        }
    }

    void refresh() {
        changedChunks.clear();
        refresh(chunks.keySet());
    }

    boolean flushChanged() {
        if (changedChunks.isEmpty()) return false;
        var changed = List.copyOf(changedChunks);
        changedChunks.clear();
        refresh(changed);
        return true;
    }

    private void refresh(Collection<ChunkKey> keys) {
        if (keys.isEmpty()) return;
        long now = System.nanoTime() / 1_000_000;
        var worlds = new IdentityHashMap<World, List<Viewer>>();
        var visible = new ArrayList<Viewer>();
        var returning = new ArrayList<Viewer>();
        var retained = new HashSet<UUID>();
        var renewals = new HashMap<UUID, List<Scene>>();
        for (var key : keys) {
            var chunk = chunks.get(key);
            if (chunk == null) continue;
            visible.clear();
            returning.clear();
            retained.clear();
            for (var viewer : worlds.computeIfAbsent(chunk.world, this::eligibleViewers)) {
                if (viewer.player().getWorld() != chunk.world) continue;
                if (sentChunk(viewer.player(), key.position())) {
                    visible.add(viewer);
                    retained.add(viewer.id());
                    chunk.leftAt.remove(viewer.id());
                } else if (chunk.scenes.stream().anyMatch(scene -> scene.watching.containsKey(viewer.id()))
                        && now - chunk.leftAt.computeIfAbsent(viewer.id(), ignored -> now) < REENTRY_GRACE_MS) {
                    retained.add(viewer.id());
                    returning.add(viewer);
                }
            }
            chunk.leftAt.keySet().retainAll(retained);
            for (var scene : chunk.scenes) {
                scene.watching.keySet().removeIf(id -> {
                    if (retained.contains(id)) return false;
                    world.clear(id, scene.id);
                    return true;
                });
                for (var viewer : visible) refresh(scene, chunk.dimension, viewer, now, renewals);
                // An already known scene still receives updates and removals during reentry.
                for (var viewer : returning) {
                    if (scene.watching.containsKey(viewer.id()))
                        refresh(scene, chunk.dimension, viewer, now, renewals);
                }
            }
        }
        renewals.forEach((id, scenes) -> renew(id, scenes, now));
    }

    private List<Viewer> eligibleViewers(World dimension) {
        var eligible = new ArrayList<Viewer>();
        for (var player : dimension.getPlayers()) {
            var id = player.getUniqueId();
            if (world.blockModels(id)) eligible.add(new Viewer(player, id, world.blockAnimations(id), world.blockDetails(id)));
        }
        return eligible;
    }

    private void refresh(Scene scene, String dimension, Viewer viewer, long now, Map<UUID, List<Scene>> renewals) {
        var id = viewer.id();
        var previous = scene.watching.get(id);
        boolean animated = viewer.animated(), detailed = viewer.detailed();
        if (previous == null || previous.revision() != scene.revision || previous.animated() != animated
                || previous.detailed() != detailed) {
            if (world.submit(id, scene.frame(dimension, previous, animated, detailed))) {
                scene.watching.put(id, new Watch(scene.revision, now + RENEW_MS, animated, detailed));
                return;
            }
        }
        if (previous != null && now >= previous.renewAt())
            renewals.computeIfAbsent(id, ignored -> new ArrayList<>()).add(scene);
    }

    private void renew(UUID id, List<Scene> scenes, long now) {
        for (int start = 0; start < scenes.size(); start += LEASE_BATCH_SIZE) {
            var batch = scenes.subList(start, Math.min(start + LEASE_BATCH_SIZE, scenes.size()));
            if (world.lease(id, batch.stream().map(scene -> scene.id).toList(), LEASE_MS)) {
                batch.forEach(scene -> scene.watching.computeIfPresent(id, (key, watch) -> watch.renew(now)));
            } else {
                for (var scene : batch) {
                    if (world.lease(id, List.of(scene.id), LEASE_MS))
                        scene.watching.computeIfPresent(id, (key, watch) -> watch.renew(now));
                    else scene.watching.computeIfPresent(id, (key, watch) -> watch.retry());
                }
            }
        }
    }

    private static long chunkKey(int x, int z) { return Integer.toUnsignedLong(x) | ((long) z << 32); }

    private static boolean sentChunk(Player player, long key) {
        try { return player.isChunkSent(key); }
        catch (AbstractMethodError | NoSuchMethodError unavailable) {
            // The client still checks that the exact native state arrived before drawing.
        }
        var position = player.getLocation();
        int distance = player.getWorld().getViewDistance();
        return Math.abs((position.getBlockX() >> 4) - (int) key) <= distance
                && Math.abs((position.getBlockZ() >> 4) - (int) (key >>> 32)) <= distance;
    }

    private void clear(Scene scene) {
        List.copyOf(scene.watching.keySet()).forEach(viewer -> world.clear(viewer, scene.id));
        byId.remove(scene.id);
    }

    @Override public void close() {
        failure.close();
        for (var chunk : chunks.values()) chunk.scenes.forEach(this::clear);
        chunks.clear();
        changedChunks.clear();
    }
}
