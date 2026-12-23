package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.Wire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientResourceReadinessTest {
    private static final String HASH = "a".repeat(64);

    @Test
    void largeStartupSurvivesALostFirstWindowWithoutStarvingAudio() {
        var readiness = new ClientResourceReadiness();
        var expected = new HashSet<Wire.Packet>();
        for (int i = 0; i < 156; i++) expected.add(visual(i, 1, true));
        var audio = new Wire.AudioBankReady(1, new Visuals.AudioBank("lab", HASH, List.of("lab:cue")), true);
        expected.forEach(readiness::enqueue);
        assertTrue(readiness.enqueue(audio));
        expected.add(audio);

        var received = new HashSet<Wire.Packet>();
        int sent = 0;
        for (long now = 0; now < 20_000; now++) {
            var packet = readiness.poll(now, false);
            if (packet == null) continue;
            sent++;
            if (now >= 1000) received.add(packet);
        }
        assertEquals(expected, received);
        assertEquals(2 * expected.size(), sent);
    }

    @Test
    void aNewerStateReplacesQueuedRetriesAndSessionClearDropsAllWork() {
        var readiness = new ClientResourceReadiness();
        var old = visual(0, 1, true);
        var replacement = visual(0, 2, false);
        assertFalse(readiness.enqueue(new Wire.Reset(1)));
        readiness.enqueue(old);
        assertEquals(old, readiness.poll(0, false));
        readiness.enqueue(replacement);
        assertNull(readiness.poll(49, false));
        assertEquals(replacement, readiness.poll(50, false));
        assertNull(readiness.poll(1250, false));
        assertEquals(replacement, readiness.poll(1300, false));
        readiness.enqueue(old);
        readiness.clear();
        assertNull(readiness.poll(10_000, false));
    }

    @Test
    void batchesDrainTheQueueInOrderAndKeepAudioAndRetries() {
        var readiness = new ClientResourceReadiness();
        var first = new ArrayList<Wire.VisualAssetReady>();
        for (int i = 0; i < 48; i++) {
            var entry = visual(i, 1, true);
            first.add(entry);
            readiness.enqueue(entry);
        }
        var audio = new Wire.AudioBankReady(1, new Visuals.AudioBank("lab", HASH, List.of("lab:cue")), true);
        readiness.enqueue(audio);
        var afterAudio = visual(48, 2, false);
        readiness.enqueue(afterAudio);

        for (int batch = 0; batch < 3; batch++) {
            var packet = assertInstanceOf(Wire.VisualReadyBatch.class, readiness.poll(batch * 50, true));
            assertEquals(first.subList(batch * 16, (batch + 1) * 16), packet.entries());
        }
        assertNull(readiness.poll(149, true));
        assertEquals(audio, readiness.poll(150, true));
        assertEquals(afterAudio, readiness.poll(200, true));
        assertNull(readiness.poll(1249, true));
        assertEquals(first.subList(0, 16),
                assertInstanceOf(Wire.VisualReadyBatch.class, readiness.poll(1250, true)).entries());
        readiness.clear();
        assertNull(readiness.poll(10_000, true));
    }

    private static Wire.VisualAssetReady visual(int index, long request, boolean ready) {
        return new Wire.VisualAssetReady(1, new ActionId("lab:asset/" + index), HASH, request, ready);
    }
}
