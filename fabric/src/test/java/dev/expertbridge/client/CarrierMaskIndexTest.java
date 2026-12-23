package dev.expertbridge.client;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarrierMaskIndexTest {
    private final CarrierMaskIndex<String, Object> masks = new CarrierMaskIndex<>();

    @Test
    void keepsMaskUntilTheLastOverlappingProjectionLeaves() {
        var carrier = new Object();
        assertTrue(masks.retain("cell", carrier));
        assertFalse(masks.retain("cell", carrier));
        assertFalse(masks.retain("cell", carrier));
        assertFalse(masks.release("cell"));
        assertFalse(masks.release("cell"));
        assertSame(carrier, masks.states().get("cell"));
        assertTrue(masks.release("cell"));
        assertTrue(masks.states().isEmpty());
    }

    @Test
    void replacingTheCarrierDoesNotCreateOrLoseAnOwner() {
        var initial = new Object();
        var next = new Object();
        assertTrue(masks.retain("cell", initial));
        assertFalse(masks.retain("cell", initial));
        var lastFrame = Map.copyOf(masks.states());
        assertTrue(masks.replace("cell", next));
        assertFalse(masks.replace("cell", next));
        assertFalse(masks.release("cell"));
        assertSame(initial, lastFrame.get("cell"));
        assertSame(next, masks.states().get("cell"));
        assertTrue(masks.release("cell"));
        assertTrue(masks.states().isEmpty());

        masks.retain("cell", initial);
        masks.retain("cell", initial);
        masks.clear();
        assertTrue(masks.retain("cell", next));
        assertTrue(masks.release("cell"));
        assertEquals(Map.of(), masks.states());
    }
}
