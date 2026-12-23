package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises real batch selection with a held dispatch, not a network or throughput benchmark. */
class ResourceBudgetBatchTest {
    @Test void directPreparationPromotesItsExistingRequestAndMeshesWithinThePriorityAllowance() throws Exception {
        var operations = new HashMap<UUID, List<VisualWire.Operation>>();
        var completed = new ArrayList<Runnable>();
        var visuals = new ServerVisuals(id -> true, (id, data) -> fail("protected dispatch expected"), () -> 1000);
        visuals.protectedDispatch((id, bytes, sent, failed) -> {
            operations.computeIfAbsent(id, ignored -> new ArrayList<>()).addAll(ResourceBundleTest.drain(
                    new ArrayList<>(List.of(bytes))));
            completed.add(() -> sent.accept(1000));
            return true;
        });
        var foreground = VisualMeshStreamTest.asset();
        var part = new VisualMesh.Part("surface", List.of(new VisualMesh.Vertex(0, 0, 0, 0, 0),
                new VisualMesh.Vertex(1, 0, 0, 1, 0), new VisualMesh.Vertex(0, 1, 0, 0, 1)),
                List.of(new VisualMesh.Triangle(0, 1, 2)));
        var mesh = new VisualMesh.Asset(new ActionId("consumer:surface"), List.of(part),
                new VisualMesh.Png(1, 1, VisualMeshCodecTest.png()));
        var backgroundMesh = new VisualMesh.Asset(new ActionId("other:surface"), mesh.parts(), mesh.texture());
        var background = new Visuals.Asset(new ActionId("other:prefetched"), List.of(new Visuals.Part("body", "",
                Visuals.Bone.INHERIT, Visuals.Kind.MODEL, Visuals.Transform.IDENTITY,
                List.of(new Visuals.Model(backgroundMesh.id().value(), 1, Visuals.Vec.ZERO, part.key())),
                1, Visuals.View.ALWAYS, 0, 0)));
        assertTrue(visuals.registerMesh(mesh));
        assertTrue(visuals.registerMesh(backgroundMesh));
        visuals.register(foreground);
        visuals.register(background);

        UUID available = UUID.randomUUID(), exhausted = UUID.randomUUID();
        visuals.negotiate(available, 1, Visuals.WIDE_RESOURCE_CHUNK_VERSION);
        visuals.negotiate(exhausted, 1, Visuals.WIDE_RESOURCE_CHUNK_VERSION);
        visuals.tick();
        completed.forEach(Runnable::run);
        completed.clear();
        for (UUID viewer : List.of(available, exhausted)) {
            assertTrue(visuals.prepareProfileAsset(viewer, 1, background.id(),
                    visuals.definitionDigest(background.id()).orElseThrow()));
            assertTrue(visuals.prepareProfileAsset(viewer, 1, foreground.id(),
                    visuals.definitionDigest(foreground.id()).orElseThrow()));
            assertTrue(visuals.prepare(viewer, foreground.id()));
        }
        var state = ((Map<?, ?>) field(visuals, "viewers")).get(exhausted);
        Field used = state.getClass().getDeclaredField("bytes");
        used.setAccessible(true);
        used.setInt(state, 64 * 1024);

        for (int tick = 0; tick < 16; tick++) {
            visuals.tick();
            completed.forEach(Runnable::run);
            completed.clear();
        }
        var backgroundPrepare = new VisualWire.Prepare(background.id(), visuals.definitionDigest(background.id()).orElseThrow(), 1);
        var foregroundPrepare = new VisualWire.Prepare(foreground.id(), visuals.definitionDigest(foreground.id()).orElseThrow(), 2);
        var defineBackground = new VisualWire.Define(background);
        var defineForeground = new VisualWire.Define(foreground);
        var foregroundChunk = VisualMeshAssembly.chunks(mesh).getFirst();
        var backgroundChunk = VisualMeshAssembly.chunks(backgroundMesh).getFirst();
        assertEquals(List.of(foregroundChunk, defineForeground, foregroundPrepare, backgroundChunk, defineBackground, backgroundPrepare),
                preparationOperations(operations.get(available)));
        assertEquals(List.of(backgroundChunk, foregroundChunk, defineBackground, defineForeground, backgroundPrepare, foregroundPrepare),
                preparationOperations(operations.get(exhausted)));

        visuals.assetReady(available, new Wire.VisualAssetReady(1, foreground.id(), foregroundPrepare.hash(),
                foregroundPrepare.request(), true));
        operations.clear();
        var nextBackground = new Visuals.Asset(new ActionId("other:next_prefetched"), background.parts());
        visuals.register(nextBackground);
        String nextDigest = visuals.definitionDigest(nextBackground.id()).orElseThrow();
        assertTrue(visuals.prepareProfileAsset(available, 1, nextBackground.id(), nextDigest));
        var first = VisualMeshStreamTest.instance(UUID.randomUUID());
        assertTrue(visuals.put(available, first));
        assertTrue(visuals.lease(available, List.of(first.id()), 3000));
        var clip = new Visuals.Animation(first.id(), "body", List.of(new Visuals.Keyframe(0, Visuals.Transform.IDENTITY),
                new Visuals.Keyframe(500, Visuals.Transform.IDENTITY)), true);
        assertTrue(visuals.animateAt(available, clip, 0));
        visuals.tick();
        assertEquals(List.of(new VisualWire.Put(first), new VisualWire.Lease(List.of(first.id()), 3000),
                new VisualWire.TimedAnimate(clip, 1000), new VisualWire.Define(nextBackground),
                new VisualWire.Prepare(nextBackground.id(), nextDigest, 3)), operations.get(available));
        completed.forEach(Runnable::run);
        completed.clear();

        operations.get(available).clear();
        used.setInt(((Map<?, ?>) field(visuals, "viewers")).get(available), 262_144 - 12_288);
        var later = new Visuals.Asset(new ActionId("other:later_prefetched"), background.parts());
        visuals.register(later);
        assertTrue(visuals.prepareProfileAsset(available, 1, later.id(), visuals.definitionDigest(later.id()).orElseThrow()));
        assertTrue(visuals.animateAt(available, clip, 50));
        visuals.tick();
        assertEquals(List.of(new VisualWire.TimedAnimate(clip, 950)), operations.get(available));
        completed.forEach(Runnable::run);
        visuals.closeOutboundPreparation();
    }

    private static List<VisualWire.Operation> preparationOperations(List<VisualWire.Operation> operations) {
        return operations.stream().filter(op -> op instanceof VisualWire.MeshChunk || op instanceof VisualWire.Define
                || op instanceof VisualWire.Prepare).toList();
    }

    @Test void negotiatedWideArchivesHaveTheirOwnBudgetAndLeaveRoomForCues() throws InterruptedException {
        var preparations = new ArrayDeque<Runnable>();
        var preparation = new ResourceChunkPreparation(preparations::addLast, 128, 4, 64L * 1024 * 1024);
        var operations = new HashMap<UUID, List<VisualWire.Operation>>();
        var delivered = new ArrayList<Runnable>();
        var visuals = new ServerVisuals(id -> true, (id, data) -> fail("protected dispatch expected"), () -> 1000, preparation);
        visuals.protectedDispatch((id, bytes, sent, failed) -> {
            operations.computeIfAbsent(id, ignored -> new ArrayList<>()).addAll(ResourceBundleTest.drain(
                    new ArrayList<>(List.of(bytes))));
            delivered.add(() -> sent.accept(1000));
            return true;
        });
        var modern = UUID.randomUUID();
        var legacy = UUID.randomUUID();
        visuals.negotiate(modern, 1, Visuals.WIDE_RESOURCE_CHUNK_VERSION);
        visuals.negotiate(legacy, 2, Visuals.WIDE_RESOURCE_CHUNK_VERSION - 1);
        byte[] archive = new byte[600_000];
        new Random(14).nextBytes(archive);
        assertTrue(visuals.installResourceBundle(modern, "archive", archive));
        assertTrue(visuals.installResourceBundle(legacy, "archive", archive));
        for (int tick = 0; tick < 30; tick++) {
            visuals.tick();
            delivered.forEach(Runnable::run);
            delivered.clear();
            if (!preparations.isEmpty()) {
                Thread.ofVirtual().start(() -> {
                    while (!preparations.isEmpty()) preparations.removeFirst().run();
                }).join();
            }
        }

        assertArchiveBudget(operations.get(modern), VisualWire.ResourceChunk.WIDE_BYTES, 262_144, 512 * 1024);
        assertArchiveBudget(operations.get(legacy), VisualWire.ResourceChunk.LEGACY_BYTES, 0, 262_144);
        var cue = new Visuals.Cue(UUID.randomUUID(), null, null, "minecraft:overworld", Visuals.Vec.ZERO, 0, 0,
                Visuals.CueShape.values()[0], 0xffffff, 1, 100, "", 1, 1);
        assertTrue(visuals.cue(modern, cue));
        visuals.tick();
        assertInstanceOf(VisualWire.CueEvent.class, operations.get(modern).getLast());
        delivered.forEach(Runnable::run);
        visuals.closeOutboundPreparation();
    }

    private static void assertArchiveBudget(List<VisualWire.Operation> operations, int chunkBytes, int lower, int upper) {
        int sent = 0;
        for (var operation : operations) {
            if (!(operation instanceof VisualWire.ResourceChunk chunk)) continue;
            assertEquals(chunkBytes, chunk.chunkBytes());
            assertEquals(sent, chunk.offset());
            sent += chunk.payloadBytes();
        }
        assertTrue(sent > lower && sent <= upper, "Unexpected archive budget: " + sent);
    }

    private static Object field(Object value, String name) throws Exception {
        Field field = value.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(value);
    }

    @Test void exhaustedSceneAllowanceDoesNotBlockTheIndependentArchiveAllowance() throws Exception {
        var now = new java.util.concurrent.atomic.AtomicLong(1000);
        var operations = new ArrayList<VisualWire.Operation>();
        var completed = new ArrayList<Runnable>();
        var visuals = new ServerVisuals(id -> true, (id, data) -> fail("protected dispatch expected"),
                now::get, new ResourceChunkPreparation(Runnable::run, 128, 4, 64L * 1024 * 1024));
        visuals.protectedDispatch((id, bytes, sent, failed) -> {
            operations.addAll(ResourceBundleTest.drain(new ArrayList<>(List.of(bytes))));
            completed.add(() -> sent.accept(now.get()));
            return true;
        });
        UUID viewer = UUID.randomUUID();
        visuals.negotiate(viewer, 1, Visuals.WIDE_RESOURCE_CHUNK_VERSION);
        visuals.tick();
        completed.forEach(Runnable::run);
        completed.clear();
        operations.clear();

        var state = ((Map<?, ?>) field(visuals, "viewers")).get(viewer);
        Field used = state.getClass().getDeclaredField("bytes");
        used.setAccessible(true);
        used.setInt(state, 262_144 - 12_288);
        @SuppressWarnings("unchecked") var pending = (Map<String, VisualWire.Operation>) field(state, "pending");
        var deferred = new VisualWire.Heartbeat();
        pending.put("pending-scene", deferred);
        byte[] archive = new byte[128];
        pending.put("archive", new VisualWire.ResourceChunk("example", "a".repeat(64), 0, 1, archive.length,
                VisualWire.ResourceChunk.WIDE_BYTES, archive));
        visuals.tick();
        assertEquals(1, operations.size());
        assertInstanceOf(VisualWire.ResourceChunk.class, operations.getFirst());
        assertSame(deferred, pending.get("pending-scene"));
        completed.forEach(Runnable::run);
        completed.clear();
        operations.clear();

        now.addAndGet(1000);
        visuals.tick();
        assertEquals(List.of(deferred), operations);
        completed.forEach(Runnable::run);
        visuals.closeOutboundPreparation();
    }

    @Test void chunksThatCannotFitInTheCurrentBatchDoNotConsumeOtherViewersBudget() throws Exception {
        var preparation = new ResourceChunkPreparation(Runnable::run, 128, 4, 64L * 1024 * 1024);
        var batches = new ArrayList<Wire.VisualBatch>();
        var visuals = new ServerVisuals(id -> true, (id, data) -> fail("protected dispatch expected"), () -> 1000, preparation);
        visuals.protectedDispatch((id, bytes, sent, failed) -> {
            batches.add((Wire.VisualBatch) Wire.decode(bytes));
            return true;
        });
        @SuppressWarnings("unchecked") var viewers = (Map<UUID, Object>) field(visuals, "viewers");
        byte[] data = new byte[16384];
        for (int i = 0; i < 64; i++) {
            UUID id = new UUID(0, i + 1);
            visuals.negotiate(id, 1, Visuals.VERSION);
            @SuppressWarnings("unchecked") var pending = (Map<String, VisualWire.Operation>) field(viewers.get(id), "pending");
            pending.clear();
            pending.put("one", new VisualWire.ResourceChunk("first", "a".repeat(64), 0, 1, data.length, data));
            pending.put("two", new VisualWire.ResourceChunk("second", "b".repeat(64), 0, 1, data.length, data));
        }
        visuals.tick();
        int expected = (1024 * 1024) / VisualWire.encode(new VisualWire.Frame(1, 1, 1000,
                new VisualWire.ResourceChunk("first", "a".repeat(64), 0, 1, data.length, data))).length;
        assertEquals(expected, batches.size(), "only selected frames consume the shared byte/frame budget");
        for (var batch : batches) {
            assertEquals(1, batch.frames().size(), "two full chunks cannot fit in one protected batch");
            assertInstanceOf(VisualWire.ResourceChunk.class, VisualWire.decode(batch.frames().getFirst()).operation());
        }
        visuals.closeOutboundPreparation();
    }

    @Test void rejectedArchiveSuffixResumesAtItsOriginalChunkAndSequence() throws Exception {
        var jobs = new ArrayDeque<Runnable>();
        var preparation = new ResourceChunkPreparation(jobs::addLast, 8, 2, 2 * 1024 * 1024);
        var visuals = new ServerVisuals(id -> true, (id, data) -> fail("protected dispatch expected"), () -> 1000, preparation);
        var frames = new ArrayList<VisualWire.Frame>();
        var completions = new ArrayDeque<Runnable>();
        boolean[] rejected = {false};
        visuals.protectedDispatch((id, bytes, sent, failed) -> {
            var frame = VisualWire.decode(((Wire.VisualBatch) Wire.decode(bytes)).frames().getFirst());
            if (frame.operation() instanceof VisualWire.Clear) {
                completions.addLast(() -> sent.accept(1000));
                return true;
            }
            var chunk = assertInstanceOf(VisualWire.ResourceChunk.class, frame.operation());
            if (chunk.index() == 1 && !rejected[0]) {
                rejected[0] = true;
                return false;
            }
            frames.add(frame);
            completions.addLast(() -> sent.accept(1000));
            return true;
        });
        var viewer = UUID.randomUUID();
        int chunkSize = VisualWire.ResourceChunk.WIDE_BYTES;
        visuals.negotiate(viewer, 1, Visuals.VERSION);
        visuals.tick();
        completions.removeFirst().run();
        assertTrue(visuals.installResourceBundle(viewer, "example", new byte[3 * chunkSize]));

        try (var worker = Executors.newSingleThreadExecutor()) {
            visuals.tick();
            while (!jobs.isEmpty()) worker.submit(jobs.removeFirst()).get();
            visuals.tick();
            assertTrue(rejected[0]);
            assertEquals(1, frames.size());
            assertEquals(0, visuals.resourceStatus(viewer).get("example").sentBytes());
            visuals.tick();
            assertEquals(1, frames.size());
            completions.removeFirst().run();
            assertEquals(chunkSize, visuals.resourceStatus(viewer).get("example").sentBytes());

            while (!jobs.isEmpty()) worker.submit(jobs.removeFirst()).get();
            visuals.tick();
            assertEquals(3, frames.size());
            long firstSequence = frames.getFirst().sequence();
            for (int i = 0; i < 3; i++) {
                assertEquals(i, assertInstanceOf(VisualWire.ResourceChunk.class, frames.get(i).operation()).index());
                assertEquals(firstSequence + i, frames.get(i).sequence());
            }
            completions.removeFirst().run();
            assertEquals(2 * chunkSize, visuals.resourceStatus(viewer).get("example").sentBytes());
            completions.removeFirst().run();
            assertEquals(3 * chunkSize, visuals.resourceStatus(viewer).get("example").sentBytes());
            assertEquals(Visuals.ResourceStage.WAITING_ACK, visuals.resourceStatus(viewer).get("example").stage());
        } finally {
            visuals.closeOutboundPreparation();
        }
    }
}
