package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class VisualLeasePriorityTest {
    private static final ActionId ASSET = new ActionId("example:transient");

    private static Asset asset() {
        return new Asset(ASSET, List.of(new Part("body", "", Bone.INHERIT, Kind.MODEL,
                Transform.IDENTITY, List.of(new Model("minecraft:paper", 1, Vec.ZERO)),
                1, View.ALWAYS, 0, 0)));
    }

    private static Instance instance(UUID id) {
        return new Instance(id, 1, ASSET, Attachment.world("minecraft:overworld", Vec.ZERO),
                Transform.IDENTITY, List.of());
    }

    private static List<VisualWire.Frame> drain(List<byte[]> packets) {
        var frames = new ArrayList<VisualWire.Frame>();
        for (var bytes : packets) {
            var wire = Wire.decode(bytes);
            if (wire instanceof Wire.VisualData data) frames.add(VisualWire.decode(data.payload()));
            else if (wire instanceof Wire.VisualBatch batch)
                for (var frame : batch.frames()) frames.add(VisualWire.decode(frame));
        }
        packets.clear();
        return frames;
    }

    @Test void activeLeaseRenewalUsesReservedBandwidthAheadOfQueuedBundleChunks() {
        UUID viewer = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.register(asset());
        server.negotiate(viewer, 1, 13);
        assertTrue(server.put(viewer, instance(id)));
        assertTrue(server.lease(viewer, List.of(id), 1500));
        server.tick();
        drain(packets);
        assertTrue(server.installResourceBundle(viewer, "example", new byte[1_000_000]));
        int chunks = 0;
        // A constant clock keeps the same one-second byte window. Fifteen full chunks fill
        // the normal budget, leaving only the reserved cleanup/lease bandwidth.
        for (int i = 0; i < 15; i++) {
            server.tick();
            chunks += (int) drain(packets).stream().filter(f -> f.operation() instanceof VisualWire.ResourceChunk).count();
        }
        assertEquals(15, chunks);
        assertTrue(server.lease(viewer, List.of(id), 1500));
        server.tick();
        var frames = drain(packets);
        assertTrue(frames.stream().anyMatch(f -> f.operation() instanceof VisualWire.Lease l
                && l.instances().contains(id)), "bulk traffic must not starve renewal");
        assertTrue(frames.stream().noneMatch(f -> f.operation() instanceof VisualWire.ResourceChunk));
    }

    @Test void firstWavePutCannotEscapeWithoutLeaseWhenBundleSaturatesWindow() {
        UUID viewer = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.register(asset()); server.negotiate(viewer, 1, 13);
        var replica = new VisualReplica(); replica.reset(1);
        server.tick();
        for (var frame : drain(packets)) assertTrue(replica.accept(frame, now.get()));
        assertTrue(server.installResourceBundle(viewer, "example", new byte[1_000_000]));
        for (int i = 0; i < 15; i++) {
            server.tick();
            for (var frame : drain(packets)) assertTrue(replica.accept(frame, now.get()));
        }
        assertTrue(server.put(viewer, instance(id)));
        assertTrue(server.lease(viewer, List.of(id), 1500));
        server.tick();
        var frames = drain(packets);
        int put = -1;
        for (int i = 0; i < frames.size(); i++)
            if (frames.get(i).operation() instanceof VisualWire.Put p && p.instance().id().equals(id)) put = i;
        assertTrue(put >= 0, "a small wave Put fits the remaining normal budget");
        assertTrue(put + 1 < frames.size(), "its first lease must be sent even when the next bulk chunk does not fit");
        assertEquals(List.of(id), ((VisualWire.Lease) frames.get(put + 1).operation()).instances());
        for (var frame : frames) assertTrue(replica.accept(frame, now.get()));
        assertEquals(Set.of(id), replica.expire(2500), "no Remove is needed to clean up a transient wave");
    }

    @Test void firstPutAndLeaseAreAdjacentAndRemovedBeforePublicationStaysRemoved() {
        UUID viewer = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.register(asset()); server.negotiate(viewer, 1, 13);
        var ids = new ArrayList<UUID>();
        for (int n = 0; n < 60; n++) {
            var id = UUID.randomUUID(); ids.add(id);
            assertTrue(server.put(viewer, instance(id)));
            assertTrue(server.lease(viewer, List.of(id), 1500));
        }
        var cancelled = ids.removeLast();
        server.remove(viewer, cancelled);
        server.tick();
        var frames = drain(packets);
        assertTrue(frames.stream().noneMatch(f -> f.operation() instanceof VisualWire.Put p
                && p.instance().id().equals(cancelled)));
        assertTrue(frames.stream().noneMatch(f -> f.operation() instanceof VisualWire.Lease l
                && l.instances().contains(cancelled)));
        for (int n = 0; n < frames.size(); n++) {
            if (!(frames.get(n).operation() instanceof VisualWire.Put put)) continue;
            assertTrue(n + 1 < frames.size());
            assertInstanceOf(VisualWire.Lease.class, frames.get(n + 1).operation());
            assertEquals(List.of(put.instance().id()), ((VisualWire.Lease) frames.get(n + 1).operation()).instances());
        }
        assertEquals(ids.size(), frames.stream().filter(f -> f.operation() instanceof VisualWire.Put).count());
        var replica = new VisualReplica(); replica.reset(1);
        for (var frame : frames) assertTrue(replica.accept(frame, 1000));
        assertEquals(Set.copyOf(ids), replica.instances().keySet());
        // Simulate disappearance of the owner before it can send a Remove. Each actual first
        // publication is already leased and expires even while unrelated heartbeats continue.
        assertEquals(Set.copyOf(ids), replica.expire(2500));
    }

    @Test void velocityRelayPublishesMappedPutBeforeItsOwnFirstLease() {
        UUID viewer = UUID.randomUUID(), source = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.negotiate(viewer, 7, 13);
        var relay = new BackendVisualRelay(server);
        relay.accept(viewer, "survival", new VisualWire.Define(asset()));
        relay.accept(viewer, "survival", new VisualWire.Put(instance(source)));
        relay.accept(viewer, "survival", new VisualWire.Lease(List.of(source), 1500));
        server.tick();
        var frames = drain(packets);
        int index = -1;
        for (int n = 0; n < frames.size(); n++) if (frames.get(n).operation() instanceof VisualWire.Put) index = n;
        assertTrue(index >= 0 && index + 1 < frames.size());
        UUID mapped = ((VisualWire.Put) frames.get(index).operation()).instance().id();
        assertNotEquals(source, mapped);
        assertEquals(List.of(mapped), ((VisualWire.Lease) frames.get(index + 1).operation()).instances());
        var replica = new VisualReplica(); replica.reset(7);
        for (var frame : frames) assertTrue(replica.accept(frame, 1000));
        assertEquals(Set.of(mapped), replica.expire(2500));
    }

    @Test void firstPutAndLeaseShareOneBatchAtFrameCountBoundary() {
        UUID viewer = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.register(asset()); server.negotiate(viewer, 1, 13);
        // Clear + Define + 62 pairs + one unleased Put = 127 frames. The next pair must
        // start a fresh batch rather than splitting across the 128-frame boundary.
        for (int n = 0; n < 62; n++) {
            UUID id = UUID.randomUUID();
            assertTrue(server.put(viewer, instance(id)));
            assertTrue(server.lease(viewer, List.of(id), 1500));
        }
        UUID permanent = UUID.randomUUID();
        assertTrue(server.put(viewer, instance(permanent)));
        UUID last = UUID.randomUUID();
        assertTrue(server.put(viewer, instance(last)));
        assertTrue(server.lease(viewer, List.of(last), 1500));
        server.tick();
        var batches = packets.stream().map(Wire::decode).map(Wire.VisualBatch.class::cast).toList();
        assertTrue(batches.size() >= 2);
        boolean found = false;
        for (var batch : batches) {
            var operations = batch.frames().stream().map(VisualWire::decode)
                    .map(VisualWire.Frame::operation).toList();
            for (int n = 0; n < operations.size(); n++) {
                if (!(operations.get(n) instanceof VisualWire.Put put)
                        || !put.instance().id().equals(last)) continue;
                assertTrue(n + 1 < operations.size(), "first lease must be in the same batch");
                assertEquals(List.of(last), ((VisualWire.Lease) operations.get(n + 1)).instances());
                found = true;
            }
        }
        assertTrue(found);
        var replica = new VisualReplica(); replica.reset(1);
        for (var frame : drain(packets)) assertTrue(replica.accept(frame, now.get()));
        now.addAndGet(1500);
        assertTrue(replica.expire(now.get()).contains(last));
        assertTrue(replica.instances().containsKey(permanent), "unleased consumers remain permanent");
    }

    private static Asset paddedAsset(int modelCount, int groupLength, int extra) {
        var parts = new ArrayList<Part>();
        for (int p = 0; p < 32; p++) {
            var models = new ArrayList<Model>();
            for (int m = 0; m < modelCount; m++) {
                String group = "a".repeat(groupLength + (p == 0 && m == 0 ? extra : 0));
                models.add(new Model("minecraft:paper", 1, Vec.ZERO, group));
            }
            parts.add(new Part("part" + p, "", Bone.INHERIT, Kind.MODEL, Transform.IDENTITY,
                    models, 1, View.ALWAYS, 0, 0));
        }
        return new Asset(ASSET, parts);
    }

    @Test void firstPutAndLeaseShareOneBatchAtByteBoundary() {
        UUID viewer = UUID.randomUUID(), id = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var packets = new ArrayList<byte[]>();
        int capacity = InternalWire.MAX_PAYLOAD;
        int clearSize = VisualWire.encode(new VisualWire.Frame(1, 0, 1000, new VisualWire.Clear())).length;
        int putSize = VisualWire.encode(new VisualWire.Frame(1, 0, 1000, new VisualWire.Put(instance(id)))).length;
        int leaseSize = VisualWire.encode(new VisualWire.Frame(1, 0, 1000,
                new VisualWire.Lease(List.of(id), 1500))).length;
        Asset chosen = null;
        // Find an ordinary valid asset where Clear+Define+Put fits, but adding Lease would
        // exceed the batch byte limit. One model's group length adjusts the final gap bytewise.
        outer: for (int models = 1; models <= 32; models++) {
            for (int groupLength = 0; groupLength <= 64; groupLength++) {
                var base = paddedAsset(models, groupLength, 0);
                final int definition;
                try { definition = VisualWire.encode(new VisualWire.Frame(1, 0, 1000,
                        new VisualWire.Define(base))).length; }
                catch (IllegalArgumentException tooLarge) { continue; }
                int withPut = 3 + 2 + clearSize + 2 + definition + 2 + putSize;
                int gap = capacity - withPut;
                if (gap < 0) continue;
                int extra = Math.max(0, gap - (leaseSize + 2) + 1);
                if (extra > 64 - groupLength) continue;
                chosen = paddedAsset(models, groupLength, extra);
                break outer;
            }
        }
        assertNotNull(chosen, "fixture must cross the byte boundary");
        var server = new ServerVisuals(v -> true, (v, b) -> packets.add(b), now::get);
        server.register(chosen); server.negotiate(viewer, 1, 13);
        assertTrue(server.put(viewer, instance(id)));
        assertTrue(server.lease(viewer, List.of(id), 1500));
        server.tick();
        var batches = packets.stream().map(Wire::decode).map(Wire.VisualBatch.class::cast).toList();
        assertTrue(batches.size() >= 2);
        boolean found = false;
        for (var batch : batches) {
            var operations = batch.frames().stream().map(VisualWire::decode)
                    .map(VisualWire.Frame::operation).toList();
            for (int n = 0; n < operations.size(); n++) {
                if (!(operations.get(n) instanceof VisualWire.Put put)
                        || !put.instance().id().equals(id)) continue;
                assertTrue(n + 1 < operations.size(), "first lease must share the byte-bounded batch");
                assertEquals(List.of(id), ((VisualWire.Lease) operations.get(n + 1)).instances());
                found = true;
            }
        }
        assertTrue(found);
    }
}
