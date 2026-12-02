package dev.expertbridge.core;

import dev.expertbridge.api.Visuals;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises real batch selection with a held dispatch, not a network or throughput benchmark. */
class ResourceBudgetBatchTest {
    private static Object field(Object value, String name) throws Exception {
        Field field = value.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(value);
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
}
