package dev.expertbridge.client;

import dev.expertbridge.api.PhysicsAbi;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientPhysicsAdmissionTest {
    @Test void rejectedHashesAndDistinctAttemptsStayBoundedUntilReset() {
        var admission = new ClientPhysicsAdmission();
        String rejected = hash(0);
        assertTrue(admission.admit(rejected, 1));
        admission.reject(rejected);
        assertFalse(admission.admit(rejected, 1));

        for (int i = 1; i < ClientPhysicsAdmission.MAX_SESSION_ATTEMPTS; i++)
            assertTrue(admission.admit(hash(i), 1));
        assertFalse(admission.admit(hash(ClientPhysicsAdmission.MAX_SESSION_ATTEMPTS), 1));

        admission.reset();
        assertFalse(admission.rejected(rejected));
        assertTrue(admission.admit(rejected, PhysicsAbi.MAX_MODULE_BYTES));
    }

    @Test void exactContextIsReservedBeforeAnotherModuleCanEnter() {
        var admission = new ClientPhysicsAdmission();
        long generation = admission.generation();
        assertTrue(admission.reserveContext(generation, ClientPhysicsAdmission.MAX_RESIDENT_CONTEXT_BYTES - 1024));
        admission.commitContext(ClientPhysicsAdmission.MAX_RESIDENT_CONTEXT_BYTES - 1024);
        assertTrue(admission.admit(hash(1), 1));
        assertFalse(admission.reserveContext(generation, 1025));
        assertTrue(admission.reserveContext(generation, 1024));
        assertFalse(admission.canAdmit(1));
        admission.releaseContext(1024);
    }

    @Test void cooldownDelaysWorkWithoutConsumingResidentCapacity() {
        var admission = new ClientPhysicsAdmission();
        long started = 1_000_000_000L;
        assertTrue(admission.preparationReady(started));
        admission.preparationStarted(started);
        assertFalse(admission.preparationReady(started + ClientPhysicsAdmission.PREPARATION_COOLDOWN_NANOS - 1));
        assertTrue(admission.preparationReady(started + ClientPhysicsAdmission.PREPARATION_COOLDOWN_NANOS));
        assertTrue(admission.canAdmit(1));
    }

    @Test void establishedResidentModuleLimitRemainsAdmissible() {
        var admission = new ClientPhysicsAdmission();
        long generation = admission.generation();
        for (int i = 0; i < ClientPhysicsAdmission.MAX_RESIDENT_MODULES; i++) {
            assertTrue(admission.admit(hash(i), PhysicsAbi.MAX_MODULE_BYTES));
            assertTrue(admission.reserveContext(generation, 1));
            admission.commitContext(1);
        }
        assertFalse(admission.canAdmit(1));
    }

    @Test void resetInvalidatesStaleContextReservations() {
        var admission = new ClientPhysicsAdmission();
        long stale = admission.generation();
        admission.reset();
        assertFalse(admission.reserveContext(stale, 1));
        assertTrue(admission.reserveContext(admission.generation(), 1));
    }

    private static String hash(int value) { return "%064x".formatted(value); }
}
