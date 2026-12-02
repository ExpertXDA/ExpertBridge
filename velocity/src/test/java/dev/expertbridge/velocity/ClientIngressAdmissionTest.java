package dev.expertbridge.velocity;

import dev.expertbridge.core.Wire;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ClientIngressAdmissionTest {
    @Test
    void onePlayerCannotRetainUnboundedFramesOrBytes() {
        var admission = new ClientIngressAdmission(40);
        var player = UUID.randomUUID();
        var leases = new ArrayList<ClientIngressAdmission.Lease>();
        for (int i = 0; i < ClientIngressAdmission.MAX_PLAYER_PENDING_FRAMES; i++) {
            var lease = admission.acquire(player, Wire.MAX_BYTES, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertNull(admission.acquire(player, Wire.MAX_BYTES, 0));
        assertEquals(ClientIngressAdmission.MAX_PLAYER_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(ClientIngressAdmission.MAX_PLAYER_RETAINED_BYTES, admission.retainedBytes());

        leases.forEach(ClientIngressAdmission.Lease::close);
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
        var retry = admission.acquire(player, Wire.MAX_BYTES, 0);
        assertNotNull(retry);
        retry.close();
        retry.close();
        assertEquals(0, admission.pendingFrames());
    }

    @Test
    void zeroLengthFramesStillReachThePendingFrameLimit() {
        var admission = new ClientIngressAdmission(1000);
        var player = UUID.randomUUID();
        var leases = new ArrayList<ClientIngressAdmission.Lease>();
        for (int frame = 0; frame < ClientIngressAdmission.MAX_PLAYER_PENDING_FRAMES; frame++) {
            var lease = admission.acquire(player, 0, 0);
            assertNotNull(lease);
            leases.add(lease);
        }
        assertNull(admission.acquire(player, 0, 0));
        assertEquals(ClientIngressAdmission.MAX_PLAYER_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
        leases.forEach(ClientIngressAdmission.Lease::close);
    }

    @Test
    void aggregateCapacityReservesExecutorForControlWork() {
        var admission = new ClientIngressAdmission(1000);
        var leases = new ArrayList<ClientIngressAdmission.Lease>();
        for (int playerIndex = 0; playerIndex < 4; playerIndex++) {
            var player = UUID.randomUUID();
            for (int frame = 0; frame < ClientIngressAdmission.MAX_PLAYER_PENDING_FRAMES; frame++) {
                var lease = admission.acquire(player, Wire.MAX_BYTES, 0);
                assertNotNull(lease);
                leases.add(lease);
            }
        }
        assertEquals(ClientIngressAdmission.MAX_PENDING_FRAMES, admission.pendingFrames());
        assertEquals(ClientIngressAdmission.MAX_RETAINED_BYTES, admission.retainedBytes());
        assertNull(admission.acquire(UUID.randomUUID(), 1, 0));
        leases.forEach(ClientIngressAdmission.Lease::close);
    }

    @Test
    void tokenBucketRejectsSustainedTrafficAndRefills() {
        var admission = new ClientIngressAdmission(1);
        var player = UUID.randomUUID();
        for (int frame = 0; frame < 6; frame++) {
            var lease = admission.acquire(player, 1, 0);
            assertNotNull(lease);
            lease.close();
        }
        assertNull(admission.acquire(player, 1, 0));
        for (int frame = 0; frame < 3; frame++) {
            var lease = admission.acquire(player, 1, 1000);
            assertNotNull(lease);
            lease.close();
        }
        assertNull(admission.acquire(player, 1, 1000));
    }

    @Test
    void disconnectAndShutdownRejectAndReleaseAdmission() {
        var admission = new ClientIngressAdmission(40);
        var player = UUID.randomUUID();
        var pending = admission.acquire(player, 16, 0);
        assertNotNull(pending);
        admission.beginDisconnect(player);
        assertNull(admission.acquire(player, 16, 0));
        admission.finishDisconnect(player);
        pending.close();
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());

        var reconnect = admission.acquire(player, 16, 0);
        assertNotNull(reconnect);
        admission.shutdown();
        reconnect.close();
        assertNull(admission.acquire(player, 16, 1000));
        assertEquals(0, admission.pendingFrames());
        assertEquals(0, admission.retainedBytes());
    }
}
