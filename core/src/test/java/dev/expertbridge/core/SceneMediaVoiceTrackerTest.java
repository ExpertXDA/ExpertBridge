package dev.expertbridge.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expertbridge.core.SceneMediaVoiceTracker.Attempt.*;

class SceneMediaVoiceTrackerTest {
    private static final class Voice {
        boolean active;
        int stops;
        Voice(boolean active) { this.active = active; }
    }
    private static final class NativePool {
        final int capacity;
        final List<Voice> all = new ArrayList<>();
        NativePool(int capacity) { this.capacity = capacity; }
        Voice play() {
            Voice v = new Voice(all.stream().filter(w -> w.active).count() < capacity);
            all.add(v);
            return v;
        }
        void stop(Voice v) { v.active = false; v.stops++; }
        void finishAll() { all.forEach(v -> v.active = false); }
        SceneMediaVoiceTracker<Voice> tracker() { return new SceneMediaVoiceTracker<>(v -> v.active, this::stop); }
    }

    @Test void thirtyTwoSilentCuesDoNotConsumeOneAudibleSlot() {
        NativePool pool = new NativePool(8); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick();
        for (int i = 0; i < 32; i++) assertEquals(SILENT, t.cue(token, 0, i, 0, pool::play));
        assertEquals(STARTED, t.cue(token, 0, 32, 1, pool::play));
        t.endTick();
        assertEquals(1, pool.all.size()); assertEquals(1, t.liveVoices());
        t.beginTick();
        for (int i = 0; i < 33; i++) assertEquals(ALREADY_ATTEMPTED, t.cue(token, 0, i, i == 32 ? 1 : 0, pool::play));
        t.endTick(); assertEquals(1, pool.all.size());
    }

    @Test void failedThirtyTwoAndCompletedStreamsDoNotBlockLaterAudibleCue() {
        for (int capacity : new int[]{2, 8}) {
            NativePool pool = new NativePool(capacity); var t = pool.tracker(); UUID token = UUID.randomUUID();
            t.beginTick();
            for (int i = 0; i < 32; i++) assertEquals(i < capacity ? STARTED : NOT_STARTED, t.cue(token, 0, i, 1, pool::play));
            t.endTick(); assertEquals(capacity, t.liveVoices()); assertEquals(32, pool.all.size());
            for (int i = capacity; i < 32; i++) assertEquals(1, pool.all.get(i).stops);
            // All actual streams end at30.0669s, but all cue windows remain open at35s.
            pool.finishAll(); t.beginTick(); assertEquals(0, t.liveVoices());
            for (int i = 0; i < 32; i++) assertEquals(ALREADY_ATTEMPTED, t.cue(token, 0, i, 1, pool::play));
            assertEquals(STARTED, t.cue(token, 0, 32, 1, pool::play));
            t.endTick(); assertEquals(1, t.liveVoices()); assertEquals(33, pool.all.size());
        }
    }

    @Test void pendingNativeHandleRemainsLiveBeforeStreamOpens() {
        NativePool pool = new NativePool(8); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); assertEquals(STARTED, t.cue(token, 0, 0, 1, pool::play)); t.endTick();
        // Allocation is active even though no decoder-open callback has happened.
        t.beginTick(); assertEquals(ALREADY_ATTEMPTED, t.cue(token, 0, 0, 1, pool::play)); t.endTick();
        assertEquals(1, t.liveVoices()); assertEquals(0, pool.all.getFirst().stops);
    }

    @Test void pauseAndLeavingCueWindowClearAttemptsForOffsetResume() {
        NativePool pool = new NativePool(0); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); assertEquals(NOT_STARTED, t.cue(token, 0, 7, 1, pool::play)); t.endTick();
        t.beginTick(); t.endTick(); // paused, out of range, unavailable source, or seek outside window
        assertEquals(0, t.trackedPrograms());
        t.beginTick(); assertEquals(NOT_STARTED, t.cue(token, 0, 7, 1, pool::play)); t.endTick();
        assertEquals(2, pool.all.size());
    }

    @Test void pauseStopsAnAllocatedVoiceAndResumeCreatesOnlyOneReplacement() {
        NativePool pool = new NativePool(8); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); t.cue(token, 0, 0, 1, pool::play); t.endTick();
        Voice old = pool.all.getFirst(); t.beginTick(); t.endTick();
        assertFalse(old.active); assertEquals(1, old.stops); assertEquals(0, t.liveVoices());
        t.beginTick(); assertEquals(STARTED, t.cue(token, 0, 0, 1, pool::play)); t.endTick();
        assertEquals(2, pool.all.size()); assertEquals(1, t.liveVoices());
    }

    @Test void newPassStopsPreviousPassBeforeNewNativeAttempt() {
        NativePool pool = new NativePool(1); var t = pool.tracker(); UUID token = UUID.randomUUID();
        for (int pass = 0; pass < 1000; pass++) {
            t.beginTick(); assertEquals(STARTED, t.cue(token, pass, 0, 1, pool::play)); t.endTick();
            assertEquals(1, t.liveVoices()); assertEquals(1, t.trackedPrograms());
        }
        assertEquals(1000, pool.all.size());
    }

    @Test void delayedOldCompletionCannotRetireReplacement() {
        NativePool pool = new NativePool(8); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); t.cue(token, 0, 0, 1, pool::play); t.endTick(); Voice old = pool.all.getFirst();
        t.stopToken(token); assertEquals(0, t.trackedPrograms());
        t.beginTick(); assertEquals(STARTED, t.cue(token, 0, 0, 1, pool::play)); t.endTick();
        old.active = false; // late completion from replaced resource/session
        t.beginTick(); assertEquals(ALREADY_ATTEMPTED, t.cue(token, 0, 0, 1, pool::play)); t.endTick();
        assertEquals(1, t.liveVoices()); assertTrue(pool.all.getLast().active);
    }

    @Test void actualGuardIsExplicitAndDoesNotQueueRejectedCue() {
        NativePool pool = new NativePool(64); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick();
        for (int i = 0; i < 32; i++) assertEquals(STARTED, t.cue(token, 0, i, 1, pool::play));
        assertEquals(LIMIT_REACHED, t.cue(token, 0, 32, 1, pool::play)); t.endTick();
        pool.finishAll(); t.beginTick();
        assertEquals(ALREADY_ATTEMPTED, t.cue(token, 0, 32, 1, pool::play));
        assertEquals(STARTED, t.cue(token, 0, 33, 1, pool::play)); t.endTick();
        assertEquals(33, pool.all.size());
    }

    @Test void completionArrivingDuringCueIterationFreesGuardSlot() {
        NativePool pool = new NativePool(64); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); for (int i = 0; i < 32; i++) t.cue(token, 0, i, 1, pool::play);
        pool.finishAll();
        assertEquals(STARTED, t.cue(token, 0, 32, 1, pool::play)); t.endTick();
        assertEquals(1, t.liveVoices());
    }

    @Test void scopesAndDisconnectRemainIndependentAndBounded() {
        NativePool pool = new NativePool(64); var t = pool.tracker(); UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        t.beginTick(); t.cue(a, 0, 0, 1, pool::play); t.cue(b, 0, 0, 1, pool::play); t.endTick();
        t.stopToken(a); assertEquals(1, t.liveVoices()); assertTrue(pool.all.getLast().active);
        t.reset(); t.reset(); assertEquals(0, t.liveVoices()); assertEquals(0, t.trackedPrograms());
        for (Voice v : pool.all) assertEquals(1, v.stops);
    }

    @Test void maximumCueIndexUsesBoundedAttemptStateWithoutNativeAllocations() {
        NativePool pool = new NativePool(8); var t = pool.tracker(); UUID token = UUID.randomUUID();
        t.beginTick(); assertEquals(SILENT, t.cue(token, 0, 99999, 0, pool::play)); t.endTick();
        assertEquals(0, t.liveVoices()); assertEquals(1, t.trackedPrograms()); assertEquals(0, pool.all.size());
        assertThrows(IllegalArgumentException.class, () -> t.cue(token, 0, 100000, 0, pool::play));
    }
}
