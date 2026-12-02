package dev.expertbridge.core;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import java.util.ArrayDeque;
import java.util.Base64;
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
