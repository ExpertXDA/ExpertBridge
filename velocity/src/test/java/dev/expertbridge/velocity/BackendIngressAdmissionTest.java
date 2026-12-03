package dev.expertbridge.velocity;

import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.OrderedFrames;
import dev.expertbridge.core.Wire;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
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
            assertTrue(admission.admitUnauthenticated(
                    player.id(), player.backend(), connection, Wire.MAX_BYTES, 0));
            var lease = admission.acquireAuthenticated(player.id(), connection, Wire.MAX_BYTES, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertTrue(admission.admitUnauthenticated(
                player.id(), player.backend(), connection, Wire.MAX_BYTES, 0));
        assertNull(admission.acquireAuthenticated(player.id(), connection, Wire.MAX_BYTES, 0));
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
            assertTrue(admission.admitUnauthenticated(
                    active.id(), active.backend(), active.connection(), 0, 0));
            var lease = admission.acquireAuthenticated(active.id(), active.connection(), 0, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertTrue(admission.admitUnauthenticated(
                active.id(), active.backend(), active.connection(), 0, 0));
        assertNull(admission.acquireAuthenticated(active.id(), active.connection(), 0, 0));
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
            admission.completeSwitch(first.id(), transition, first.backend(), secondConnection);
            var second = new ActivePlayer(first.id(), first.backend(), secondConnection);
            fillConnection(admission, second, allLeases);
            assertFalse(admission.admitUnauthenticated(
                    first.id(), first.backend(), new Object(), 0, 0));
        }
        assertEquals(BackendIngressAdmission.MAX_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(BackendIngressAdmission.MAX_RETAINED_BYTES, admission.retainedBytes());
        var extra = activate(admission, new Object());
        assertTrue(admission.admitUnauthenticated(
                extra.id(), extra.backend(), extra.connection(), 1, 0));
        assertNull(admission.acquireAuthenticated(extra.id(), extra.connection(), 1, 0));
        allLeases.forEach(BackendIngressAdmission.Lease::close);
    }

    @Test
    void rateLimitsRejectFloodsAndRefill() {
        var admission = new BackendIngressAdmission();
        var active = activate(admission, new Object());
        for (int frame = 0; frame < BackendIngressAdmission.CONNECTION_RATE_BURST; frame++) {
            assertTrue(admission.admitUnauthenticated(
                    active.id(), active.backend(), active.connection(), 1, 0));
            var lease = admission.acquireAuthenticated(active.id(), active.connection(), 1, 0);
            assertNotNull(lease);
            lease.close();
        }
        assertFalse(admission.admitUnauthenticated(
                active.id(), active.backend(), active.connection(), 1, 0));
        for (int frame = 0; frame < BackendIngressAdmission.CONNECTION_RATE_PER_SECOND; frame++) {
            assertTrue(admission.admitUnauthenticated(
                    active.id(), active.backend(), active.connection(), 1, 1000));
            var lease = admission.acquireAuthenticated(active.id(), active.connection(), 1, 1000);
            assertNotNull(lease);
            lease.close();
        }
        assertFalse(admission.admitUnauthenticated(
                active.id(), active.backend(), active.connection(), 1, 1000));
    }

    @Test
    void unauthenticatedFloodDoesNotConsumeAuthenticatedCapacity() {
        var admission = new BackendIngressAdmission();
        var attacker = activate(admission, new Object());
        for (int frame = 0;
                frame < BackendIngressAdmission.PRE_AUTH_CONNECTION_FRAME_BURST;
                frame++)
            assertTrue(admission.admitUnauthenticated(
                    attacker.id(), attacker.backend(), attacker.connection(), 1, 0));
        assertFalse(admission.admitUnauthenticated(
                attacker.id(), attacker.backend(), attacker.connection(), 1, 0));
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());

        var legitimate = activate(admission, new Object());
        assertTrue(admission.admitUnauthenticated(
                legitimate.id(), legitimate.backend(), legitimate.connection(), Wire.MAX_BYTES, 0));
        var lease = admission.acquireAuthenticated(
                legitimate.id(), legitimate.connection(), Wire.MAX_BYTES, 0);
        assertNotNull(lease);
        lease.close();
    }

    @Test
    void backendPreAuthenticationBudgetSpansPlayerConnections() {
        var admission = new BackendIngressAdmission();
        for (int connectionIndex = 0; connectionIndex < 2; connectionIndex++) {
            var attacker = activate(admission, "hostile", new Object());
            for (int frame = 0;
                    frame < BackendIngressAdmission.PRE_AUTH_CONNECTION_FRAME_BURST;
                    frame++)
                assertTrue(admission.admitUnauthenticated(
                        attacker.id(), attacker.backend(), attacker.connection(), 1, 0));
        }
        var blocked = activate(admission, "hostile", new Object());
        assertFalse(admission.admitUnauthenticated(
                blocked.id(), blocked.backend(), blocked.connection(), 1, 0));

        var metrics = admission.preAuthMetrics();
        assertEquals(1, metrics.rejectedFrames());
        assertEquals(1, metrics.rejectedBytes());

        var legitimate = activate(admission, "healthy", new Object());
        assertTrue(admission.admitUnauthenticated(
                legitimate.id(), legitimate.backend(), legitimate.connection(), 1, 0));
        var lease = admission.acquireAuthenticated(
                legitimate.id(), legitimate.connection(), 1, 0);
        assertNotNull(lease);
        lease.close();
    }

    @Test
    void backendPreAuthenticationByteBudgetSpansConnectionsAndRefills() {
        var admission = new BackendIngressAdmission();
        var first = activate(admission, "hostile", new Object());
        for (int frame = 0;
                frame < BackendIngressAdmission.PRE_AUTH_CONNECTION_FRAME_BURST;
                frame++)
            assertTrue(admission.admitUnauthenticated(
                    first.id(), first.backend(), first.connection(), Wire.MAX_BYTES, 0));

        var second = activate(admission, "hostile", new Object());
        assertFalse(admission.admitUnauthenticated(
                second.id(), second.backend(), second.connection(), Wire.MAX_BYTES, 0));
        assertEquals(Wire.MAX_BYTES, admission.preAuthMetrics().rejectedBytes());
        assertTrue(admission.admitUnauthenticated(
                second.id(), second.backend(), second.connection(), Wire.MAX_BYTES, 1000));
    }

    @Test
    void globalPreAuthenticationFrameBudgetSpansBackends() {
        var admission = new BackendIngressAdmission();
        for (int backendIndex = 0; backendIndex < 4; backendIndex++) {
            String backend = "backend-" + backendIndex;
            for (int connectionIndex = 0; connectionIndex < 2; connectionIndex++) {
                var active = activate(admission, backend, new Object());
                for (int frame = 0;
                        frame < BackendIngressAdmission.PRE_AUTH_CONNECTION_FRAME_BURST;
                        frame++)
                    assertTrue(admission.admitUnauthenticated(
                            active.id(), active.backend(), active.connection(), 0, 0));
            }
        }
        var extra = activate(admission, "extra", new Object());
        assertFalse(admission.admitUnauthenticated(
                extra.id(), extra.backend(), extra.connection(), 0, 0));
    }

    @Test
    void globalPreAuthenticationByteBudgetSpansBackends() {
        var admission = new BackendIngressAdmission();
        for (int backendIndex = 0; backendIndex < 4; backendIndex++) {
            var active = activate(admission, "backend-" + backendIndex, new Object());
            for (int frame = 0;
                    frame < BackendIngressAdmission.PRE_AUTH_CONNECTION_FRAME_BURST;
                    frame++)
                assertTrue(admission.admitUnauthenticated(
                        active.id(), active.backend(), active.connection(), Wire.MAX_BYTES, 0));
        }
        var extra = activate(admission, "extra", new Object());
        assertFalse(admission.admitUnauthenticated(
                extra.id(), extra.backend(), extra.connection(), Wire.MAX_BYTES, 0));
    }

    @Test
    void lifecycleRejectsStaleSourcesAndShutdown() {
        var admission = new BackendIngressAdmission();
        var old = activate(admission, new Object());
        assertTrue(admission.admitUnauthenticated(
                old.id(), old.backend(), old.connection(), 16, 0));
        var pending = admission.acquireAuthenticated(old.id(), old.connection(), 16, 0);
        assertNotNull(pending);

        long transition = admission.beginSwitch(old.id());
        assertFalse(admission.admitUnauthenticated(
                old.id(), old.backend(), old.connection(), 16, 0));
        var currentConnection = new Object();
        admission.completeSwitch(old.id(), transition, old.backend(), currentConnection);
        assertFalse(admission.admitUnauthenticated(
                old.id(), old.backend(), old.connection(), 16, 0));
        assertFalse(admission.admitUnauthenticated(
                old.id(), "other-backend", currentConnection, 16, 0));
        assertTrue(admission.admitUnauthenticated(
                old.id(), old.backend(), currentConnection, 16, 0));
        var current = admission.acquireAuthenticated(old.id(), currentConnection, 16, 0);
        assertNotNull(current);
        pending.close();
        current.close();

        long disconnect = admission.beginDisconnect(old.id());
        assertFalse(admission.admitUnauthenticated(
                old.id(), old.backend(), currentConnection, 16, 0));
        admission.finishDisconnect(old.id(), disconnect);
        assertFalse(admission.admitUnauthenticated(
                old.id(), old.backend(), currentConnection, 16, 0));

        var reconnectedSource = new Object();
        long reconnect = admission.beginSwitch(old.id());
        admission.completeSwitch(old.id(), reconnect, old.backend(), reconnectedSource);
        assertTrue(admission.admitUnauthenticated(
                old.id(), old.backend(), reconnectedSource, 16, 0));
        var lease = admission.acquireAuthenticated(old.id(), reconnectedSource, 16, 0);
        assertNotNull(lease);
        admission.shutdown();
        lease.close();
        assertFalse(admission.admitUnauthenticated(
                old.id(), old.backend(), reconnectedSource, 16, 1000));
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
    }

    @Test
    void reorderRetentionStaysChargedUntilDispatchExpiryOrClear() {
        var admission = new BackendIngressAdmission();
        var active = activate(admission, new Object());
        var ordered = new OrderedFrames();
        var delivered = new ArrayList<Long>();

        var second = acquire(admission, active, 32, 0);
        ordered.offer(
                frame(active.id(), 2),
                0,
                value -> delivered.add(value.sequence()),
                second::close);
        assertEquals(1, admission.pendingFrames());
        assertEquals(32, admission.retainedBytes());

        var first = acquire(admission, active, 32, 1);
        ordered.offer(
                frame(active.id(), 1),
                1,
                value -> delivered.add(value.sequence()),
                first::close);
        assertEquals(List.of(1L, 2L), delivered);
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());

        var replay = acquire(admission, active, 32, 2);
        ordered.offer(
                frame(active.id(), 2),
                2,
                value -> delivered.add(value.sequence()),
                replay::close);
        assertEquals(0, admission.pendingFrames());

        var expiring = acquire(admission, active, 32, 10);
        ordered.offer(
                frame(active.id(), 4),
                10,
                value -> delivered.add(value.sequence()),
                expiring::close);
        ordered.expire(1_509, value -> delivered.add(value.sequence()));
        assertEquals(1, admission.pendingFrames());
        ordered.expire(1_510, value -> delivered.add(value.sequence()));
        assertEquals(List.of(1L, 2L, 4L), delivered);
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());

        var retired = acquire(admission, active, 32, 1_511);
        ordered.offer(
                frame(active.id(), 6),
                1_511,
                value -> delivered.add(value.sequence()),
                retired::close);
        ordered.clear();
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
    }

    private static ActivePlayer activate(BackendIngressAdmission admission, Object connection) {
        return activate(admission, "backend", connection);
    }

    private static ActivePlayer activate(
            BackendIngressAdmission admission, String backend, Object connection) {
        var player = UUID.randomUUID();
        long transition = admission.beginSwitch(player);
        admission.completeSwitch(player, transition, backend, connection);
        return new ActivePlayer(player, backend, connection);
    }

    private static void fillConnection(
            BackendIngressAdmission admission,
            ActivePlayer active,
            ArrayList<BackendIngressAdmission.Lease> leases) {
        for (int frame = 0; frame < BackendIngressAdmission.MAX_CONNECTION_PENDING_FRAMES; frame++) {
            assertTrue(admission.admitUnauthenticated(
                    active.id(), active.backend(), active.connection(), Wire.MAX_BYTES, 0));
            var lease = admission.acquireAuthenticated(
                    active.id(), active.connection(), Wire.MAX_BYTES, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
    }

    private static BackendIngressAdmission.Lease acquire(
            BackendIngressAdmission admission, ActivePlayer active, int bytes, long now) {
        assertTrue(admission.admitUnauthenticated(active.id(), active.backend(), active.connection(), bytes, now));
        var lease = admission.acquireAuthenticated(active.id(), active.connection(), bytes, now);
        assertNotNull(lease);
        return lease;
    }

    private static InternalWire.Frame frame(UUID player, long sequence) {
        return new InternalWire.Frame(
                InternalWire.UI, player, UUID.randomUUID(), sequence, new byte[] {1});
    }

    private record ActivePlayer(UUID id, String backend, Object connection) {}
}
