package dev.expertbridge.core;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServerPhysicsSchedulingTest {
    private static final byte[] MODULE = Base64.getDecoder().decode(
            "AGFzbQEAAAABEgNgAAF/YAJ/fwBgBH9/f38BfwMJCAAAAAAAAQICBQQBAQEBB4oBBxJicmlkZ2VfYWJpX3ZlcnNpb24AABBicmlkZ2VfaW5wdXRfcHRyAAEVYnJpZGdlX2lucHV0X2NhcGFjaXR5AAIRYnJpZGdlX291dHB1dF9wdHIAAxZicmlkZ2Vfb3V0cHV0X2NhcGFjaXR5AAQLYnJpZGdlX2luaXQABgticmlkZ2Vfc3RlcAAHCtQCCAQAQQELBABBAAsGAEGg0QALBgBBgOAACwUAQeAoCzYAIAFBATYCACABIAAoAgQ2AgQgAUEwNgIIIAEgACkDODcDECABQRhqIABB2ABqQcAA/AoAAAs2ACAAIAIQBSACRAAAAAAAAAhAOQNgIAJEAAAAAAAAAEA5A3AgAkQAAAAAAADwPzkDgAFBkAELxQECAX8EfCABQdgBRwRAQX8PCyAAIAIQBSAAKAIouESN7bWg98awPqIgACsDUKIhBSAAKwPQASEGA0AgACAEaisDoAEhByAAIARqKwOoASEIIAggBiAHoUQAAAAAAAAyQKIgCEQAAAAAAAAIQKKhIAWioCEIIAIgBGogByAIIAWioDkDYCACIARqIAg5A2ggByEGIARBEGoiBEEwSQ0ACyACIAArA1ggAisDgAEgACsDwAGhoDkDGCACIAIrA4gBOQMwQZABCw==");

    @Test void slowModuleIsChargedWithoutRetiringTheUnservedOwner() {
        var nanos = new ScriptedNanos();
        var server = new ServerPhysics((viewer, packet, control, dispatched, failed) -> true, () -> 0, nanos);
        var attacker = new Authority();
        var victim = new Authority();
        var attackOwner = server.owner("attack");
        var victimOwner = server.owner("victim");
        assertTrue(attackOwner.start(attackOwner.register(MODULE), spec(1), attacker));
        assertTrue(victimOwner.start(victimOwner.register(MODULE), spec(2), victim));

        server.tick();
        server.tick();
        int victimBeforePressure = victim.accepted;

        tick(server, nanos, 0, 0, ServerPhysics.STEP_NANOS, ServerPhysics.STEP_NANOS, ServerPhysics.STEP_NANOS);
        for (int turn = 1; turn < 4; turn++) {
            long base = turn * ServerPhysics.STEP_NANOS;
            tick(server, nanos, base, base, base, base, base,
                    base + ServerPhysics.STEP_NANOS, base + ServerPhysics.STEP_NANOS);
        }

        assertEquals(Physics.End.BUDGET_OVERLOAD, attacker.stopped);
        assertNull(victim.stopped);
        assertEquals(victimBeforePressure + 3, victim.accepted);
        assertEquals(1L, server.diagnostics().get("objects").longValue());
        server.tick();
        assertEquals(victimBeforePressure + 4, victim.accepted);
    }

    @Test void anotherStepWaitsWhenTheRemainingBudgetIsShorterThanTheCompletedStep() {
        var nanos = new ScriptedNanos();
        var server = new ServerPhysics((viewer, packet, control, dispatched, failed) -> true, () -> 0, nanos);
        var owner = server.owner("fixtures");
        var kernel = owner.register(MODULE);
        var first = new Authority();
        var next = new Authority();
        assertTrue(owner.start(kernel, spec(1), first));
        assertTrue(owner.start(kernel, spec(2), next));
        server.tick();
        server.tick();
        int firstBefore = first.accepted;
        int nextBefore = next.accepted;

        long cost = 1_100_000;
        tick(server, nanos, 0, 0, cost, cost, cost);
        assertEquals(firstBefore + 1, first.accepted);
        assertEquals(nextBefore, next.accepted);
        tick(server, nanos, cost, cost, 2 * cost, 2 * cost, 2 * cost);
        assertEquals(firstBefore + 1, first.accepted);
        assertEquals(nextBefore + 1, next.accepted);
    }

    @Test void queuedSpawnsRespectViewerCapacityAndFillSlotsReleasedByStops() {
        var clientObjects = new HashSet<UUID>();
        var server = new ServerPhysics((viewer, packet, control, dispatched, failed) -> {
            if (packet instanceof PhysicsWire.Batch batch) {
                batch.states().stream().filter(state -> state.spawn() != null)
                        .forEach(state -> clientObjects.add(state.id()));
            } else if (packet instanceof PhysicsWire.Stop stop) {
                clientObjects.remove(stop.id());
            }
            dispatched.run();
            return true;
        }, () -> 0);
        var viewer = new UUID(0, 1000);
        var owner = server.owner("fixtures");
        var kernel = owner.register(MODULE);
        server.receive(viewer, new PhysicsWire.Features(7, PhysicsAbi.VERSION));
        for (int id = 1; id <= 128; id++) publish(owner, kernel, spec(id), viewer, 1, false);

        server.tick();
        server.tick();
        server.tick();
        assertEquals(96, clientObjects.size());
        assertFalse(clientObjects.contains(spec(97).id()));

        owner.stop(spec(1).id());
        server.tick();
        server.tick();
        assertEquals(96, clientObjects.size());
        assertTrue(clientObjects.contains(spec(97).id()));
        assertFalse(clientObjects.contains(spec(1).id()));
    }

    @Test void predictionStopSurvivesStaggeringAndAQueuedResume() {
        var sent = new ArrayList<PhysicsWire.State>();
        var held = new ArrayDeque<Runnable>();
        var server = new ServerPhysics((viewer, packet, control, dispatched, failed) -> {
            if (packet instanceof PhysicsWire.Batch batch) {
                sent.addAll(batch.states());
                if (sent.size() == 2) {
                    held.addLast(dispatched);
                    return true;
                }
            }
            dispatched.run();
            return true;
        }, () -> 0);
        var viewer = new UUID(0, 41);
        var owner = server.owner("reflection");
        var kernel = owner.register(MODULE);
        var object = new Physics.ObjectSpec(new UUID(0, 2), 1, "minecraft:overworld", 1, 2,
                Visuals.Vec.ZERO, Visuals.Vec.ZERO, Visuals.Rotation.IDENTITY, new byte[8], true);
        server.receive(viewer, new PhysicsWire.Features(7, PhysicsAbi.VERSION));
        owner.prepare(kernel, viewer);
        server.tick();
        server.receive(viewer, new PhysicsWire.Prepared(7, kernel.sha256(), true));
        publish(owner, kernel, object, viewer, 1, true);
        server.tick();
        assertTrue(server.ready(viewer, object.id()));
        publish(owner, kernel, object, viewer, 2, true);
        server.tick();
        assertEquals(1, held.size());

        // The even object normally skips tick 3. Keep its contact while tick 4 publishes resumed motion.
        publish(owner, kernel, object, viewer, 3, false);
        server.tick();
        publish(owner, kernel, object, viewer, 4, true);
        assertEquals(2, sent.size());
        held.removeFirst().run();
        server.tick();
        var contact = sent.getLast();
        assertEquals(3, contact.tick());
        assertEquals(3, contact.output().position().x());
        assertFalse(contact.control().predict());
    }

    private static void publish(Physics.Owner owner, Physics.Kernel kernel, Physics.ObjectSpec object,
                                UUID viewer, int step, boolean predict) {
        var control = new Physics.Control(50_000, predict ? 1 : 0, 0, step * 50_000L, new byte[0], predict);
        var state = new PhysicsAbi.Output(1, 2, new Visuals.Vec(step, 0, 0), Visuals.Vec.ZERO,
                Visuals.Rotation.IDENTITY, new byte[0], List.of());
        assertTrue(owner.publish(kernel, object, control, state, Set.of(viewer)));
    }

    private static Physics.ObjectSpec spec(long id) {
        return new Physics.ObjectSpec(new UUID(0, id), 1, "minecraft:overworld", 1, id,
                Visuals.Vec.ZERO, Visuals.Vec.ZERO, Visuals.Rotation.IDENTITY, new byte[8], false);
    }

    private static void tick(ServerPhysics server, ScriptedNanos nanos, long... readings) {
        nanos.script(readings);
        server.tick();
        assertTrue(nanos.readings.isEmpty(), "scheduler must consume the deterministic timing trace");
    }

    private static final class ScriptedNanos implements LongSupplier {
        final ArrayDeque<Long> readings = new ArrayDeque<>();
        long current;

        void script(long... values) {
            assertTrue(readings.isEmpty());
            for (long value : values) readings.addLast(value);
        }

        @Override public long getAsLong() {
            if (!readings.isEmpty()) current = readings.removeFirst();
            return current;
        }
    }

    private static final class Authority implements Physics.Authority {
        int accepted;
        Physics.End stopped;

        @Override public Physics.Control controls(long tick, PhysicsAbi.Output previous) {
            return new Physics.Control(PhysicsAbi.NOMINAL_STEP_MICROS, 1, tick, tick * PhysicsAbi.NOMINAL_STEP_MICROS,
                    new byte[0], true);
        }

        @Override public Physics.Scene scene(long tick) {
            return (kind, start, end) -> Physics.QueryResult.unknown();
        }

        @Override public Set<UUID> viewers() { return Set.of(); }

        @Override public PhysicsAbi.Output accept(long tick, PhysicsAbi.Output proposed) {
            accepted++;
            return proposed;
        }

        @Override public void stopped(Physics.End reason) { stopped = reason; }
    }
}
