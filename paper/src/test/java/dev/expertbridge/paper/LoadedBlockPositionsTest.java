package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBlocks.Position;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LoadedBlockPositionsTest {
    private static final ActionId LAMP = new ActionId("fixture:lamp");
    private static final ActionId STAIR = new ActionId("fixture:stair");

    @Test
    void offThreadGuardProtectsUnknownChunksAndOnlyMarkedCellsInScannedChunks() {
        var index = new LoadedBlockPositions();
        var world = UUID.randomUUID();
        var position = new Position(world, -1, 200, -1);
        var neighbor = new Position(world, -2, 200, -1);
        org.junit.jupiter.api.Assertions.assertTrue(index.hasStoredCarrier(position));
        index.add(LAMP, position);
        index.indexed(world, -1, -1);
        org.junit.jupiter.api.Assertions.assertTrue(index.hasStoredCarrier(position));
        org.junit.jupiter.api.Assertions.assertFalse(index.hasStoredCarrier(neighbor));
        index.remove(LAMP, position);
        org.junit.jupiter.api.Assertions.assertFalse(index.hasStoredCarrier(position));
        index.unload(world, -1, -1);
        org.junit.jupiter.api.Assertions.assertTrue(index.hasStoredCarrier(neighbor));
    }

    @Test
    void positionsAreScopedToTheAffectedTypesAndDetachedFromReentrantChanges() {
        var index = new LoadedBlockPositions();
        var world = UUID.randomUUID();
        var lamp = new Position(world, -1, 200, 3);
        var stair = new Position(world, -2, 200, 3);
        index.add(LAMP, lamp);
        index.add(LAMP, lamp);
        index.add(STAIR, stair);

        var snapshot = index.positions(Set.of(LAMP));
        index.remove(LAMP, lamp);
        index.add(STAIR, lamp);

        assertEquals(List.of(new LoadedBlockPositions.Entry(LAMP, lamp)), snapshot);
        assertEquals(List.of(), index.positions(Set.of(LAMP)));
        assertEquals(Set.of(new LoadedBlockPositions.Entry(STAIR, lamp),
                new LoadedBlockPositions.Entry(STAIR, stair)), Set.copyOf(index.positions(Set.of(STAIR))));
    }

    @Test
    void chunkAndWorldUnloadRemoveOnlyTheirOwnPositions() {
        var index = new LoadedBlockPositions();
        var world = UUID.randomUUID();
        var otherWorld = UUID.randomUUID();
        var removed = new Position(world, -1, 200, -1);
        var neighbor = new Position(world, 0, 200, -1);
        var other = new Position(otherWorld, -1, 200, -1);
        index.add(LAMP, removed);
        index.add(LAMP, neighbor);
        index.add(LAMP, other);

        index.unload(world, -1, -1);
        assertEquals(Set.of(new LoadedBlockPositions.Entry(LAMP, neighbor),
                new LoadedBlockPositions.Entry(LAMP, other)), Set.copyOf(index.positions(Set.of(LAMP))));
        index.unload(world);
        assertEquals(List.of(new LoadedBlockPositions.Entry(LAMP, other)), index.positions(Set.of(LAMP)));
        index.clear();
        assertEquals(List.of(), index.positions(Set.of(LAMP)));
    }
}
