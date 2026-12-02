package dev.expertbridge.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientResourceReloadGuardTest {
    @Test void successfulAppliesReleaseTheUnusedRecoveryPermit() {
        var guard = new ClientResourceReloadGuard();
        for (int i = 0; i < ClientResourceReloadGuard.MAX_RELOADS - 1; i++) {
            assertTrue(guard.reserve());
            guard.applied();
        }
        assertFalse(guard.reserve());
    }

    @Test void failuresConsumeBothPermitsAndReconnectPreservesPacing() {
        var guard = new ClientResourceReloadGuard();
        long start = System.nanoTime();
        guard.started(start);
        for (int i = 0; i < ClientResourceReloadGuard.MAX_RELOADS / 2; i++) assertTrue(guard.reserve());
        assertFalse(guard.reserve());
        guard.connectionOpened();
        assertTrue(guard.reserve());
        assertEquals(ClientResourceReloadGuard.MIN_INTERVAL_NANOS, guard.delay(start));
    }
}
