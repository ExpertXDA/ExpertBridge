package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class PlayerVisualIdentityTest {
    private static final UUID ONLINE = UUID.fromString("9e7c2d06-828c-4363-8545-76cda872ce0c");
    private static final String NAME = "ExpertX_DA";

    @Test
    void offlineBackendCanAddressOnlineLocalAvatar() {
        var offline = UUID.fromString("3e338238-04f7-321d-82da-44d9ac0f43ed");
        assertEquals(offline, PlayerVisualIdentity.offline(NAME));
        assertTrue(PlayerVisualIdentity.matchesLocal(ONLINE, NAME, ONLINE, offline));
    }

    @Test
    void acceptsActualAndAdvertisedProfiles() {
        UUID advertised = UUID.randomUUID();
        assertTrue(PlayerVisualIdentity.matchesLocal(ONLINE, NAME, null, ONLINE));
        assertTrue(PlayerVisualIdentity.matchesLocal(ONLINE, NAME, advertised, advertised));
    }

    @Test
    void rejectsUnrelatedPlayersAndAbsentIdentity() {
        assertFalse(PlayerVisualIdentity.matchesLocal(ONLINE, NAME, ONLINE, UUID.randomUUID()));
        assertFalse(PlayerVisualIdentity.matchesLocal(ONLINE, NAME, null, null));
        assertFalse(
                PlayerVisualIdentity.matchesLocal(
                        ONLINE, null, null, PlayerVisualIdentity.offline(NAME)));
        assertFalse(
                PlayerVisualIdentity.matchesLocal(
                        ONLINE, "", null, PlayerVisualIdentity.offline("")));
        assertFalse(
                PlayerVisualIdentity.matchesLocal(
                        ONLINE, NAME.toLowerCase(), null, PlayerVisualIdentity.offline(NAME)));
    }
}
