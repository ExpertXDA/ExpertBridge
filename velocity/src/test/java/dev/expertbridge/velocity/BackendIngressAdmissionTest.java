package dev.expertbridge.velocity;

import dev.expertbridge.core.Wire;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BackendIngressAdmissionTest {
    @Test
    void oneConnectionCannotRetainUnboundedFramesOrBytes() {
        var admission = new BackendIngressAdmission();
        var player = activate(admission, new Object());
        var connection = player.connection();
        var leases = new ArrayList<BackendIngressAdmission.Lease>();
        for (int frame = 0; frame < BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES; frame++) {
            var lease = admission.acquire(player.id(), connection, Wire.MAX_BYTES, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertNull(admission.acquire(player.id(), connection, Wire.MAX_BYTES, 0));
        assertEquals(BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(BackendIngressAdmission.MAX_CONNECTION_RETAINED_BYTES, admission.retainedBytes());

        leases.forEach(BackendIngressAdmission.Lease::close);
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
    }

    @Test
    void zeroLengthFramesStillReachTheConnectionLimit() {
        var admission = new BackendIngressAdmission();
        var active = activate(admission, new Object());
        var leases = new ArrayList<BackendIngressAdmission.Lease>();
        for (int frame = 0; frame < BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES; frame++) {
            var lease = admission.acquire(active.id(), active.connection(), 0, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertNull(admission.acquire(active.id(), active.connection(), 0, 0));
        assertEquals(BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
        leases.forEach(BackendIngressAdmission.Lease::close);
    }

    @Test
    void playerAndGlobalBudgetsCoverConnectionChanges() {
        var admission = new BackendIngressAdmission();
        var allLeases = new ArrayList<BackendIngressAdmission.Lease>();
        for (int playerIndex = 0; playerIndex < 4; playerIndex++) {
            var first = activate(admission, new Object());
            fillConnection(admission, first, allLeases);
            var secondConnection = new Object();
            long transition = admission.beginSwitch(first.id());
            admission.completeSwitch(first.id(), transition, secondConnection);
            var second = new ActivePlayer(first.id(), secondConnection);
            fillConnection(admission, second, allLeases);
            assertNull(admission.acquire(first.id(), new Object(), 1, 0));
        }
        assertEquals(BackendIngressAdmission.MAX_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(BackendIngressAdmission.MAX_RETAINED_BYTES, admission.retainedBytes());
        var extra = activate(admission, new Object());
        assertNull(admission.acquire(extra.id(), extra.connection(), 1, 0));
        allLeases.forEach(BackendIngressAdmission.Lease::close);
    }

    @Test
    void rateLimitsRejectFloodsAndRefill() {
        var admission = new BackendIngressAdmission();
        var active = activate(admission, new Object());
        for (int frame = 0; frame < BackendIngressAdmission.CONNECTION_RATE_BURST; frame++) {
            var lease = admission.acquire(active.id(), active.connection(), 1, 0);
            assertNotNull(lease);
            lease.close();
        }
        assertNull(admission.acquire(active.id(), active.connection(), 1, 0));
        for (int frame = 0; frame < BackendIngressAdmission.CONNECTION_RATE_PER_SECOND; frame++) {
            var lease = admission.acquire(active.id(), active.connection(), 1, 1000);
            assertNotNull(lease);
            lease.close();
        }
        assertNull(admission.acquire(active.id(), active.connection(), 1, 1000));
    }

    @Test
    void lifecycleRejectsStaleSourcesAndShutdown() {
        var admission = new BackendIngressAdmission();
        var old = activate(admission, new Object());
        var pending = admission.acquire(old.id(), old.connection(), 16, 0);
        assertNotNull(pending);

        long transition = admission.beginSwitch(old.id());
        assertNull(admission.acquire(old.id(), old.connection(), 16, 0));
        var currentConnection = new Object();
        admission.completeSwitch(old.id(), transition, currentConnection);
        assertNull(admission.acquire(old.id(), old.connection(), 16, 0));
        var current = admission.acquire(old.id(), currentConnection, 16, 0);
        assertNotNull(current);
        pending.close();
        current.close();

        long disconnect = admission.beginDisconnect(old.id());
        assertNull(admission.acquire(old.id(), currentConnection, 16, 0));
        admission.finishDisconnect(old.id(), disconnect);
        assertNull(admission.acquire(old.id(), currentConnection, 16, 0));

        var reconnectedSource = new Object();
        long reconnect = admission.beginSwitch(old.id());
        admission.completeSwitch(old.id(), reconnect, reconnectedSource);
        var lease = admission.acquire(old.id(), reconnectedSource, 16, 0);
        assertNotNull(lease);
        admission.shutdown();
        lease.close();
        assertNull(admission.acquire(old.id(), reconnectedSource, 16, 1000));
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
    }

    private static ActivePlayer activate(BackendIngressAdmission admission, Object connection) {
        var player = UUID.randomUUID();
        long transition = admission.beginSwitch(player);
        admission.completeSwitch(player, transition, connection);
        return new ActivePlayer(player, connection);
    }

    private static void fillConnection(
            BackendIngressAdmission admission,
            ActivePlayer active,
            ArrayList<BackendIngressAdmission.Lease> leases) {
        for (int frame = 0; frame < BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES; frame++) {
            var lease = admission.acquire(active.id(), active.connection(), Wire.MAX_BYTES, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
    }

    private record ActivePlayer(UUID id, Object connection) {}
}
