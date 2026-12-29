package dev.expertbridge.api;

import java.util.Optional;
import java.util.Set;

/** Native data-pack biomes. The server registry is authoritative and synced to clients on login. */
public interface CustomBiomes {
    /** All non-vanilla entries in the current world registry. */
    Set<ActionId> definitions();

    /** Read a loaded cell without loading a chunk. Includes vanilla biomes. */
    Optional<ActionId> biome(CustomBlocks.Position position);

    /** Change one native 4×4×4 biome cell. A false result means no edit was accepted. */
    boolean set(CustomBlocks.Position position, ActionId biome);
}
