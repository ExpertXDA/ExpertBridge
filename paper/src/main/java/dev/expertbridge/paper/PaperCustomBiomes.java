package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBiomes;
import dev.expertbridge.api.CustomBlocks.Position;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;

/** Only the server's data-pack registry can provide a biome holder that survives chunk serialization. */
final class PaperCustomBiomes implements CustomBiomes {
    private record Chunk(UUID world, int x, int z) {}
    private final Set<Chunk> dirty = new HashSet<>();

    @Override public Set<ActionId> definitions() {
        checkThread();
        var result = new HashSet<ActionId>();
        for (var biome : Registry.BIOME) {
            var key = Registry.BIOME.getKey(biome);
            if (key != null && !key.getNamespace().equals("minecraft"))
                result.add(new ActionId(key.asString()));
        }
        return Set.copyOf(result);
    }

    @Override public Optional<ActionId> biome(Position at) {
        var world = loaded(at);
        if (world == null) return Optional.empty();
        var key = Registry.BIOME.getKey(world.getBiome(at.x(), at.y(), at.z()));
        return key == null ? Optional.empty() : Optional.of(new ActionId(key.asString()));
    }

    @Override public boolean set(Position at, ActionId id) {
        var world = loaded(at);
        if (world == null) return false;
        var key = NamespacedKey.fromString(id.value());
        if (key == null) return false;
        var biome = Registry.BIOME.get(key);
        if (biome == null) return false;
        if (world.getBiome(at.x(), at.y(), at.z()) == biome) return true;
        world.setBiome(at.x(), at.y(), at.z(), biome);
        dirty.add(new Chunk(at.world(), at.x() >> 4, at.z() >> 4));
        return true;
    }

    void publish() {
        if (dirty.isEmpty()) return;
        for (var chunk : Set.copyOf(dirty)) {
            dirty.remove(chunk);
            var world = Bukkit.getWorld(chunk.world());
            if (world != null && world.isChunkLoaded(chunk.x(), chunk.z()))
                world.refreshChunk(chunk.x(), chunk.z());
        }
    }

    private static World loaded(Position at) {
        checkThread();
        var world = Bukkit.getWorld(at.world());
        return world != null && at.y() >= world.getMinHeight() && at.y() < world.getMaxHeight()
                && world.isChunkLoaded(at.x() >> 4, at.z() >> 4) ? world : null;
    }

    private static void checkThread() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Biome access requires the server thread");
    }
}
