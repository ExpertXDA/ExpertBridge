package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class VisualLeaseTest {
    private static final ActionId ASSET = new ActionId("example:leased");

    private static Asset asset() {
        return new Asset(ASSET, List.of(new Part("body", "", Bone.TORSO, Kind.MODEL,
                Transform.IDENTITY, List.of(new Model("minecraft:paper", 1, Vec.ZERO)),
                1, View.ALWAYS, 0, 0)));
    }

    private static Instance instance(UUID id, long generation) {
        return new Instance(id, generation, ASSET,
                Attachment.world("minecraft:overworld", Vec.ZERO), Transform.IDENTITY, List.of());
    }

    private static Animation animation(UUID id) {
        return new Animation(id, "body", List.of(new Keyframe(0, Transform.IDENTITY),
                new Keyframe(1000, Transform.IDENTITY)), true);
    }

    private static List<VisualWire.Frame> frames(List<byte[]> bytes) {
        return bytes.stream().map(b -> VisualWire.decode(((Wire.VisualData) Wire.decode(b)).payload())).toList();
    }

    private static VisualReplica replica(UUID id) {
        var replica = new VisualReplica();
        replica.reset(1);
        assertTrue(replica.accept(new VisualWire.Frame(1, 0, 0, new VisualWire.Clear()), 1));
        assertTrue(replica.accept(new VisualWire.Frame(1, 1, 0, new VisualWire.Define(asset())), 1));
        assertTrue(replica.accept(new VisualWire.Frame(1, 2, 0, new VisualWire.Put(instance(id, 1))), 1));
        return replica;
    }

    @Test void boundedWireRoundTripPreservesAppendIndexAndRejectsOlderSchemas() {
        var ids = IntStream.range(0, 256).mapToObj(n -> new UUID(0, n)).toList();
        var frame = new VisualWire.Frame(1, 4, 1000, new VisualWire.Lease(ids, 6000));
        byte[] encoded = VisualWire.encode(frame);
        assertEquals(7, encoded[0]);
        assertEquals(15, encoded[25]);
        assertEquals(frame, VisualWire.decode(encoded));
        encoded[0] = 6;
        assertThrows(IllegalArgumentException.class, () -> VisualWire.decode(encoded));
        assertThrows(IllegalArgumentException.class, () -> new VisualWire.Lease(List.of(), 6000));
        assertThrows(IllegalArgumentException.class, () -> new VisualWire.Lease(List.of(ids.getFirst(), ids.getFirst()), 6000));
        assertThrows(IllegalArgumentException.class, () -> new VisualWire.Lease(ids, 999));
        assertThrows(IllegalArgumentException.class, () -> new VisualWire.Lease(ids, 30_001));
        var tooMany = new ArrayList<>(ids);
        tooMany.add(UUID.randomUUID());
        assertThrows(IllegalArgumentException.class, () -> new VisualWire.Lease(tooMany, 6000));
    }

    @Test void expiryRemovesInstanceAnimationSurfaceAndLatePacketsDoNotReviveIt() {
        UUID id = UUID.randomUUID();
        var r = replica(id);
        assertTrue(r.accept(new VisualWire.Frame(1, 3, 100, new VisualWire.Animate(animation(id))), 100));
        assertTrue(r.accept(new VisualWire.Frame(1, 4, 100,
                new VisualWire.SurfaceMotion(new Surface(id, "body", 1, 1, .2f), 0)), 100));
        assertTrue(r.accept(new VisualWire.Frame(1, 5, 100, new VisualWire.Lease(List.of(id), 1000)), 100));
        var renewal = new VisualWire.Lease(List.of(id), 6000);
        assertTrue(r.expire(1099).isEmpty());
        assertFalse(r.hasLocallyExpiredLease(renewal));
        assertEquals(Set.of(id), r.expire(1100));
        assertTrue(r.hasLocallyExpiredLease(renewal));
        assertTrue(r.instances().isEmpty());
        assertTrue(r.animations(id).isEmpty());
        assertNull(r.surface(id, "body"));
        assertTrue(r.accept(new VisualWire.Frame(1, 6, 1100, renewal), 1100));
        assertTrue(r.accept(new VisualWire.Frame(1, 7, 1100, new VisualWire.Put(instance(id, 1))), 1100));
        assertTrue(r.accept(new VisualWire.Frame(1, 8, 1100, new VisualWire.Animate(animation(id))), 1100));
        assertTrue(r.instances().isEmpty());
        assertTrue(r.animations(id).isEmpty());
        assertTrue(r.synchronizedState());
        assertTrue(r.accept(new VisualWire.Frame(1, 9, 1100, new VisualWire.Remove(id, 1)), 1100));
        assertFalse(r.hasLocallyExpiredLease(renewal));
    }

    @Test void renewalIsIndependentPerInstanceAndNotAHeartbeatSideEffect() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var r = replica(first);
        r.accept(new VisualWire.Frame(1, 3, 100, new VisualWire.Put(instance(second, 1))), 100);
        r.accept(new VisualWire.Frame(1, 4, 100, new VisualWire.Lease(List.of(first, second), 1000)), 100);
        r.accept(new VisualWire.Frame(1, 5, 800, new VisualWire.Lease(List.of(second), 1000)), 800);
        r.accept(new VisualWire.Frame(1, 6, 900, new VisualWire.Heartbeat()), 900);
        assertEquals(Set.of(first), r.expire(1100));
        assertEquals(Set.of(second), r.instances().keySet());
        assertEquals(Set.of(second), r.expire(1800));
    }

    @Test void authoritativeSnapshotCanRestoreTheSameGenerationAfterLocalExpiry() {
        UUID id = UUID.randomUUID();
        var r = replica(id);
        r.accept(new VisualWire.Frame(1, 3, 100, new VisualWire.Lease(List.of(id), 1000)), 100);
        r.expire(1100);
        r.accept(new VisualWire.Frame(1, 4, 1200, new VisualWire.Clear()), 1200);
        r.accept(new VisualWire.Frame(1, 5, 1200, new VisualWire.Define(asset())), 1200);
        r.accept(new VisualWire.Frame(1, 6, 1200, new VisualWire.Put(instance(id, 1))), 1200);
        r.accept(new VisualWire.Frame(1, 7, 1200, new VisualWire.Lease(List.of(id), 6000)), 1200);
        assertEquals(instance(id, 1), r.instances().get(id));
        assertTrue(r.expire(7199).isEmpty());
        assertEquals(Set.of(id), r.expire(7200));
    }

    @Test void expiryRemovesDependentChildrenWithoutLeakingTheirAnimation() {
        UUID parent = UUID.randomUUID(), child = UUID.randomUUID();
        var r = replica(parent);
        var nested = new Instance(child, 1, ASSET,
                Attachment.node("minecraft:overworld", parent, "body", Vec.ZERO), Transform.IDENTITY, List.of());
        r.accept(new VisualWire.Frame(1, 3, 100, new VisualWire.Put(nested)), 100);
        r.accept(new VisualWire.Frame(1, 4, 100, new VisualWire.Animate(animation(child))), 100);
        r.accept(new VisualWire.Frame(1, 5, 100, new VisualWire.Lease(List.of(parent), 1000)), 100);
        assertEquals(Set.of(parent, child), r.expire(1100));
        assertTrue(r.instances().isEmpty());
        assertTrue(r.animations(child).isEmpty());
    }

    @Test void serverCoalescesRenewalsAndExpiresWithoutReplayingStaleSnapshot() {
        UUID viewer = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var bytes = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> bytes.add(b), now::get);
        server.register(asset());
        server.negotiate(viewer, 1, 7);
        assertTrue(server.put(viewer, instance(id, 1)));
        assertTrue(server.lease(viewer, List.of(id), 6000));
        assertTrue(server.lease(viewer, List.of(id), 5000));
        server.tick();
        var leases = frames(bytes).stream().map(VisualWire.Frame::operation)
                .filter(VisualWire.Lease.class::isInstance).map(VisualWire.Lease.class::cast).toList();
        assertEquals(List.of(new VisualWire.Lease(List.of(id), 5000)), leases);
        now.set(6000);
        bytes.clear();
        server.tick();
        assertFalse(server.lease(viewer, List.of(id), 6000));
        assertFalse(server.put(viewer, instance(id, 1)));
        bytes.clear();
        server.snapshot(viewer);
        server.tick();
        assertEquals(0L, server.diagnostics().get("instances"));
        assertTrue(frames(bytes).stream().noneMatch(f -> f.operation() instanceof VisualWire.Put));
        assertTrue(server.put(viewer, instance(id, 2)));
    }

    @Test void leasesAreOptionalForOldConsumersAndAtomicForUnknownIds() {
        UUID viewer = UUID.randomUUID(), old = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var bytes = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> bytes.add(b), now::get);
        server.register(asset());
        server.negotiate(viewer, 1, 7);
        server.negotiate(old, 2, 6);
        server.put(viewer, instance(id, 1));
        server.put(old, instance(id, 1));
        assertFalse(server.lease(old, List.of(id), 1000));
        assertFalse(server.lease(viewer, List.of(id, UUID.randomUUID()), 1000));
        now.set(100_000);
        server.tick();
        assertEquals(2L, server.diagnostics().get("instances"));
        assertTrue(frames(bytes).stream().noneMatch(f -> f.operation() instanceof VisualWire.Lease));
    }

    @Test void proxyMapsOnlyBackendOwnedLeaseIds() {
        UUID viewer = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var bytes = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> bytes.add(b), now::get);
        server.negotiate(viewer, 1, 7);
        var relay = new BackendVisualRelay(server);
        relay.accept(viewer, "survival", new VisualWire.Define(asset()));
        relay.accept(viewer, "survival", new VisualWire.Put(instance(id, 1)));
        relay.accept(viewer, "survival", new VisualWire.Lease(List.of(id), 6000));
        server.tick();
        var lease = frames(bytes).stream().map(VisualWire.Frame::operation)
                .filter(VisualWire.Lease.class::isInstance).map(VisualWire.Lease.class::cast).findFirst().orElseThrow();
        assertEquals(1, lease.instances().size());
        assertNotEquals(id, lease.instances().getFirst());
        now.set(7000);
        server.tick();
        assertEquals(0L, server.diagnostics().get("instances"));
    }
}
