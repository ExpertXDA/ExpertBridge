package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBlocks.Position;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Index of saved positions in loaded chunks, including positions without an active definition. */
final class LoadedBlockPositions {
    private record ChunkRef(UUID world, int x, int z) {
        static ChunkRef of(Position position) {
            return new ChunkRef(position.world(), position.x() >> 4, position.z() >> 4);
        }
    }

    record Entry(ActionId type, Position position) {}

    private final Map<ChunkRef, Map<ActionId, Set<Position>>> chunks = new HashMap<>();
    private final Map<ActionId, Set<ChunkRef>> types = new HashMap<>();

    private final Set<ChunkRef> indexed = new HashSet<>();

    synchronized void indexed(UUID world, int x, int z) {
        indexed.add(new ChunkRef(world, x, z));
    }

    synchronized boolean hasStoredCarrier(Position position) {
        var chunk = ChunkRef.of(position);
        if (!indexed.contains(chunk)) return true;
        var entries = chunks.get(chunk);
        if (entries == null) return false;
        for (var positions : entries.values()) if (positions.contains(position)) return true;
        return false;
    }

    synchronized void add(ActionId type, Position position) {
        var chunk = ChunkRef.of(position);
        var inChunk = chunks.computeIfAbsent(chunk, ignored -> new HashMap<>());
        inChunk.computeIfAbsent(type, ignored -> {
            types.computeIfAbsent(type, key -> new HashSet<>()).add(chunk);
            return new HashSet<>();
        }).add(position);
    }

    synchronized void remove(ActionId type, Position position) {
        var chunk = ChunkRef.of(position);
        var inChunk = chunks.get(chunk);
        if (inChunk == null) return;
        var positions = inChunk.get(type);
        if (positions == null || !positions.remove(position) || !positions.isEmpty()) return;
        inChunk.remove(type);
        removeTypeChunk(type, chunk);
        if (inChunk.isEmpty()) chunks.remove(chunk);
    }

    /** A detached snapshot, because block callbacks may modify the index during presentation refresh. */
    List<Entry> positions(Set<ActionId> affected) {
        var entries = new ArrayList<Entry>();
        for (var type : affected) {
            var locations = types.get(type);
            if (locations == null) continue;
            for (var chunk : locations)
                for (var position : chunks.get(chunk).get(type))
                    entries.add(new Entry(type, position));
        }
        return entries;
    }

    synchronized void unload(UUID world, int x, int z) {
        var chunk = new ChunkRef(world, x, z);
        indexed.remove(chunk);
        var removed = chunks.remove(chunk);
        if (removed != null)
            for (var type : removed.keySet()) removeTypeChunk(type, chunk);
    }

    synchronized void unload(UUID world) {
        indexed.removeIf(chunk -> chunk.world().equals(world));
        var iterator = chunks.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!entry.getKey().world().equals(world)) continue;
            for (var type : entry.getValue().keySet()) removeTypeChunk(type, entry.getKey());
            iterator.remove();
        }
    }

    synchronized void clear() {
        indexed.clear();
        chunks.clear();
        types.clear();
    }

    private void removeTypeChunk(ActionId type, ChunkRef chunk) {
        var locations = types.get(type);
        locations.remove(chunk);
        if (locations.isEmpty()) types.remove(type);
    }
}
