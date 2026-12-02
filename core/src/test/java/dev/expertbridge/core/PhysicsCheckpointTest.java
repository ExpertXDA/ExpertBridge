package dev.expertbridge.core;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsCheckpointTest {
    private static final UUID ID = UUID.fromString("c4e7b5d7-72b0-4ded-a967-0cc04001e780");
    private static final byte[] EMPTY = new byte[0];

    @Test void deltaUsesTheDispatchedCheckpointAndReproducesItsSuccessorExactly() {
        var first = state(100, 1, true);
        var next = state(102, 1.125, false);
        var delta = assertDoesNotThrow(() -> PhysicsWire.compact(first, next));
        assertNotNull(delta);
        assertTrue(PhysicsWire.encode(delta).length < PhysicsWire.encode(next).length);
        var batch = (PhysicsWire.CompactBatch) PhysicsWire.decode(
                PhysicsWire.encode(new PhysicsWire.CompactBatch(first.epoch(), List.of(first, delta))));
        var decoded = (PhysicsWire.Delta) batch.states().get(1);
        var received = PhysicsWire.apply((PhysicsWire.State) batch.states().getFirst(), decoded);
        assertArrayEquals(PhysicsWire.encode(next), PhysicsWire.encode(received));
        var later = state(106, 1.5, false);
        var patch = PhysicsWire.compact(next, later);
        assertNotNull(patch);
        assertThrows(IllegalArgumentException.class, () -> PhysicsWire.apply(first, patch));
        assertArrayEquals(PhysicsWire.encode(later), PhysicsWire.encode(PhysicsWire.apply(received, patch)));
    }

    @Test void malformedOffsetsAndWrongIdentityDoNotChangeTheBase() {
        var first = state(100, 1, true);
        var next = state(102, 1.125, false);
        var delta = PhysicsWire.compact(first, next);
        assertNotNull(delta);
        var original = PhysicsWire.encode(first);
        byte[] outsideFrame = {(byte) 0xff, (byte) 0xff, 0, 1, 0};
        assertThrows(IllegalArgumentException.class, () -> PhysicsWire.apply(first, new PhysicsWire.Delta(
                delta.epoch(), delta.id(), delta.generation(), delta.tick(), delta.baseTick(), delta.size(), outsideFrame)));
        assertThrows(IllegalArgumentException.class, () -> PhysicsWire.apply(first, new PhysicsWire.Delta(
                delta.epoch(), UUID.randomUUID(), delta.generation(), delta.tick(), delta.baseTick(), delta.size(), delta.patch())));
        assertArrayEquals(original, PhysicsWire.encode(first));
        assertNull(PhysicsWire.compact(next, first));
    }

    private static PhysicsWire.State state(long tick, double x, boolean spawn) {
        var at = new Visuals.Vec(x, 64, -100);
        var spec = spawn ? new Physics.ObjectSpec(ID, 1, "minecraft:overworld", 1, 42,
                at, Visuals.Vec.ZERO, Visuals.Rotation.IDENTITY, EMPTY, true) : null;
        var control = new Physics.Control(50_000, 1, 2, tick * 50_000, EMPTY, true);
        var output = new PhysicsAbi.Output(1, 42, at, Visuals.Vec.ZERO, Visuals.Rotation.IDENTITY, new byte[64], List.of());
        return new PhysicsWire.State(3, ID, 1, tick, spec, "b".repeat(64), control, output);
    }
}
