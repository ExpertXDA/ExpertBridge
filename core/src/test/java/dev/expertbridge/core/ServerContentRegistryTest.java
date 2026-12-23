package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ServerContentRegistryTest {
    @Test
    void rejectsCollisionsAcrossOwnersKindsAndRevisions() {
        var registry = new ServerContentRegistry();
        var id = new ActionId("consumer:cell");
        var initial = registry.register(id, "Consumer", Kind.BLOCK, 1);
        assertThrows(IllegalArgumentException.class, () -> registry.register(id, "Other", Kind.BLOCK, 2));
        assertThrows(IllegalArgumentException.class, () -> registry.register(id, "Consumer", Kind.MOB, 2));
        assertThrows(IllegalArgumentException.class, () -> registry.register(id, "Consumer", Kind.BLOCK, 1));
        assertSame(initial, registry.find(id).orElseThrow());

        var revised = registry.register(id, "consumer", Kind.BLOCK, 2);
        registry.remove(initial);
        assertEquals(List.of(revised), registry.entries());

        registry.remove(revised);
        assertTrue(registry.find(id).isEmpty());
        registry.register(id, "Other", Kind.NETWORK, 1);
        registry.remove(revised);
        assertEquals(Kind.NETWORK, registry.find(id).orElseThrow().kind());
    }
}
