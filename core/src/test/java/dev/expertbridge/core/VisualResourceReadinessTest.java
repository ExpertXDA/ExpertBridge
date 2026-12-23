package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VisualResourceReadinessTest {
    private final UUID viewer = UUID.randomUUID();
    private final AtomicLong now = new AtomicLong(1000);
    private final List<byte[]> bytes = new ArrayList<>();
    private final ServerVisuals service = new ServerVisuals(id -> true, (id, value) -> bytes.add(value), now::get);
    private Asset asset() { return new Asset(new ActionId("consumer:prepared"), List.of(
            new Part("surface", "", Bone.INHERIT, Kind.MODEL, Transform.IDENTITY,
            List.of(new Model("consumer:surface", 1, Vec.ZERO, "surface")), 1, View.ALWAYS, 0, 0))); }
    private void install() {
        service.registerMesh(VisualMeshStreamTest.mesh());
        service.register(asset());
        service.negotiate(viewer, 17, 7);
    }
    private List<VisualWire.Frame> frames() {
        return bytes.stream().map(Wire::decode).flatMap(packet -> {
            if (packet instanceof Wire.VisualBatch batch) return batch.frames().stream();
            return java.util.stream.Stream.of(((Wire.VisualData) packet).payload());
        }).map(VisualWire::decode).toList();
    }
    @Test void lateMeshInvalidatesOnlyDefinitionsThatReferenceItsItem() {
        var pending = asset();
        var ordinary = new Asset(new ActionId("consumer:ordinary"), List.of(
                new Part("surface", "", Bone.INHERIT, Kind.MODEL, Transform.IDENTITY,
                        List.of(new Model("minecraft:stone", 1, Vec.ZERO)), 1, View.ALWAYS, 0, 0)));
        service.register(pending);
        service.register(ordinary);
        var missingMeshHash = service.definitionDigest(pending.id()).orElseThrow();
        var ordinaryHash = service.definitionDigest(ordinary.id()).orElseThrow();

        var mesh = VisualMeshStreamTest.mesh();
        service.registerMesh(mesh);
        assertNotEquals(missingMeshHash, service.definitionDigest(pending.id()).orElseThrow());
        assertSame(ordinaryHash, service.definitionDigest(ordinary.id()).orElseThrow());

        service.unregisterMesh(mesh.id());
        assertTrue(service.definition(pending.id()).isEmpty());
        assertSame(ordinaryHash, service.definitionDigest(ordinary.id()).orElseThrow());
    }
    private VisualWire.Prepare drain(VisualReplica replica) {
        VisualWire.Prepare result = null;
        for (int pass = 0; pass < 5; pass++) {
            service.tick();
            for (var frame : frames()) {
                assertTrue(replica.accept(frame, now.get()));
                if (frame.operation() instanceof VisualWire.Prepare prepare) result = prepare;
            }
            bytes.clear(); now.addAndGet(1000);
        }
        return Objects.requireNonNull(result);
    }
    @Test void manifestAndHashedMeshDoNotImplyGpuReadinessAndStaleAckCannotRestoreIt() {
        install();
        assertTrue(service.prepare(viewer, asset().id()));
        assertFalse(service.ready(viewer, asset().id()));
        var replica = new VisualReplica(); replica.reset(17);
        var request = drain(replica);
        assertTrue(replica.instances().isEmpty(), "preloading must not publish the effect");
        assertEquals(1, replica.meshes().size());
        assertFalse(service.ready(viewer, asset().id()));
        service.assetReady(viewer, new Wire.VisualAssetReady(18, request.asset(), request.hash(), request.request(), true));
        service.assetReady(viewer, new Wire.VisualAssetReady(17, request.asset(), "0".repeat(64), request.request(), true));
        service.assetReady(viewer, new Wire.VisualAssetReady(17, request.asset(), request.hash(), request.request()+1, true));
        assertFalse(service.ready(viewer, asset().id()));
        var ack = new Wire.VisualAssetReady(17, request.asset(), request.hash(), request.request(), true);
        assertEquals(ack, Wire.decode(Wire.encode(ack)));
        service.assetReady(viewer, ack);
        assertTrue(service.ready(viewer, asset().id()));
        service.snapshot(viewer);
        assertFalse(service.ready(viewer, asset().id()));
        service.assetReady(viewer, ack);
        assertFalse(service.ready(viewer, asset().id()), "old snapshot request must stay invalid");
        var next = drain(replica);
        assertTrue(next.request() > request.request());
        service.assetReady(viewer, new Wire.VisualAssetReady(17, next.asset(), next.hash(), next.request(), true));
        assertTrue(service.ready(viewer, asset().id()));
        service.assetReady(viewer, new Wire.VisualAssetReady(17, next.asset(), next.hash(), next.request(), false));
        assertFalse(service.ready(viewer, asset().id()));
    }
    @Test void surfaceKeepsTimelineAcrossSnapshotAndIsRemovedWithItsInstance() {
        install(); var id = UUID.randomUUID();
        service.put(viewer, new Instance(id, 1, asset().id(), Attachment.world("minecraft:overworld", Vec.ZERO), Transform.IDENTITY, List.of()));
        var surface = new Surface(id, "surface", 1.2f, .8f, .25f);
        assertTrue(service.surfaceAt(viewer, surface, 350));
        var replica = new VisualReplica(); replica.reset(17); drainWithoutPrepare(replica);
        assertEquals(650, replica.surface(id, "surface").startedMillis());
        service.snapshot(viewer); drainWithoutPrepare(replica);
        assertEquals(650, replica.surface(id, "surface").startedMillis());
        service.remove(viewer, id); drainWithoutPrepare(replica);
        assertNull(replica.surface(id, "surface"));
        assertFalse(service.surfaceAt(viewer, surface, 0));
    }

    @Test void profileReleaseIsReferenceCountedAndCannotRetireAnotherEpochOrAnExplicitPreparation() {
        install();
        service.negotiate(viewer, 17, Visuals.PREPARE_RELEASE_VERSION);
        var id = asset().id();
        var hash = service.definitionDigest(id).orElseThrow();
        assertTrue(service.prepareProfileAsset(viewer, 17, id, hash));
        assertTrue(service.pinProfileAsset(viewer, 17, id));
        assertTrue(service.pinProfileAsset(viewer, 17, id));
        assertFalse(service.pinProfileAsset(viewer, 18, id));
        var replica = new VisualReplica();
        replica.reset(17);
        var first = drain(replica);
        service.unpinProfileAsset(viewer, 18, id);
        service.unpinProfileAsset(viewer, 17, id);
        drainWithoutPrepare(replica);
        assertEquals(first, replica.preparations().get(id));

        service.unpinProfileAsset(viewer, 17, id);
        // A brief reacquisition cancelled before dispatch must leave the older pending release intact.
        assertTrue(service.prepareProfileAsset(viewer, 17, id, hash));
        assertTrue(service.pinProfileAsset(viewer, 17, id));
        service.unpinProfileAsset(viewer, 17, id);
        drainWithoutPrepare(replica);
        assertFalse(replica.preparations().containsKey(id));

        assertTrue(service.prepareProfileAsset(viewer, 17, id, hash));
        assertTrue(service.pinProfileAsset(viewer, 17, id));
        assertTrue(service.prepare(viewer, id));
        var next = drain(replica);
        assertTrue(next.request() > first.request());
        service.unpinProfileAsset(viewer, 17, id);
        drainWithoutPrepare(replica);
        assertEquals(next, replica.preparations().get(id));
        var delayed = new VisualWire.Frame(17, replica.sequence() + 1, now.get(),
                new VisualWire.Unprepare(id, first.request()));
        assertTrue(replica.accept(delayed, now.get()));
        assertEquals(next, replica.preparations().get(id));
    }
    private void drainWithoutPrepare(VisualReplica replica) {
        for (int pass=0; pass<5; pass++) { service.tick();
            for (var frame:frames()) assertTrue(replica.accept(frame, now.get()));
            bytes.clear(); now.addAndGet(1000); }
    }
    @Test void proxyAcknowledgesOriginalIdentityOnlyAfterScopedGpuReadiness() {
        service.negotiate(viewer, 17, 7);
        var relay = new BackendVisualRelay(service);
        var mesh = VisualMeshStreamTest.mesh();
        for (var chunk : VisualMeshAssembly.chunks(mesh)) relay.accept(viewer, "arena", chunk);
        relay.accept(viewer, "arena", new VisualWire.Define(asset()));
        var original = new VisualWire.Prepare(asset().id(), VisualResourceHash.hash(asset(),
                id -> id.equals(mesh.id()) ? VisualMeshAssembly.sha256(VisualMeshCodec.encode(mesh)) : null), 81);
        relay.accept(viewer, "arena", original);
        assertTrue(relay.ready(viewer).isEmpty());
        var replica = new VisualReplica(); replica.reset(17);
        var scoped = drain(replica);
        assertNotEquals(original.asset(), scoped.asset());
        assertNotEquals(original.hash(), scoped.hash());
        service.assetReady(viewer, new Wire.VisualAssetReady(17, original.asset(), original.hash(), original.request(), true));
        assertTrue(relay.ready(viewer).isEmpty());
        service.assetReady(viewer, new Wire.VisualAssetReady(17, scoped.asset(), scoped.hash(), scoped.request(), true));
        assertEquals(List.of(original), relay.ready(viewer));
        assertTrue(relay.ready(viewer).isEmpty(), "ack is delivered once");
        relay.clear(viewer);
        assertTrue(relay.ready(viewer).isEmpty());
    }

    @Test void oldClientsKeepFallbackAndSurfaceLimitsRejectNonfiniteMotion() {
        service.register(asset()); service.negotiate(viewer, 17, 6);
        assertFalse(service.prepare(viewer, asset().id()));
        assertFalse(service.ready(viewer, asset().id()));
        assertFalse(service.surfaceAt(viewer, new Surface(UUID.randomUUID(), "surface", 0, 1, 1), 0));
        assertThrows(IllegalArgumentException.class, () -> new Surface(UUID.randomUUID(), "surface", Float.NaN, 1, .2f));
        assertThrows(IllegalArgumentException.class, () -> new Surface(UUID.randomUUID(), "surface", 1, 0, .2f));
        assertThrows(IllegalArgumentException.class, () -> new Surface(UUID.randomUUID(), "surface", 1, 1, 0));
        var operation = new VisualWire.SurfaceMotion(new Surface(UUID.randomUUID(), "surface", 1, 1, .2f), 0);
        var frame = new VisualWire.Frame(17, 0, 1000, operation);
        assertEquals(frame, VisualWire.decode(VisualWire.encode(frame)));
        var encoded = VisualWire.encode(frame); encoded[0] = 6;
        assertThrows(IllegalArgumentException.class, () -> VisualWire.decode(encoded));
    }
}
