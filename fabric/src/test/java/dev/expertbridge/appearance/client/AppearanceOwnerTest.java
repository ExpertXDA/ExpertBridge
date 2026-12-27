package dev.expertbridge.appearance.client;

import dev.expertbridge.core.PlayerVisualIdentity;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AppearanceOwnerTest {
    private final UUID local = UUID.randomUUID();
    private final UUID listed = UUID.randomUUID();
    private final UUID offline = PlayerVisualIdentity.offline("CosmeticsTest");
    private final AppearanceOwner profile = new AppearanceOwner(local, listed, offline);

    @Test void splitLoginAndSceneOwnersResolveBothWays() {
        assertTrue(profile.matches(offline));
        assertEquals(6, profile.lookup(Map.of(offline, 6), id -> false));
        assertTrue(profile.matches(listed));
        assertEquals("pet", profile.lookup(Map.of(listed, "pet"), id -> false));
    }

    @Test void exactEntryWinsAndForeignActorsAreNeverBorrowed() {
        assertEquals("exact", profile.lookup(Map.of(local, "exact", offline, "alias"), id -> true));
        assertNull(profile.lookup(Map.of(offline, "remote"), offline::equals));
        assertNull(profile.lookup(Map.of(listed, "remote"), listed::equals));
        UUID stranger = UUID.randomUUID();
        assertFalse(profile.matches(stranger));
        assertFalse(profile.matches(null));
        assertNull(profile.lookup(Map.of(stranger, "remote"), id -> false));
    }

    @Test void handlesMissingPlayerListAndReconnectWithDifferentProfile() {
        var first = new AppearanceOwner(local, null, offline);
        assertEquals(6, first.lookup(Map.of(offline, 6), id -> false));
        var next = new AppearanceOwner(UUID.randomUUID(), null, PlayerVisualIdentity.offline("Next"));
        assertFalse(next.matches(local));
        assertFalse(next.matches(offline));
        assertNull(next.lookup(Map.of(offline, 6), id -> false));
    }
}
