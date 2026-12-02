package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;
import java.util.function.*;

/**
 * Client-thread audio bookkeeping. A cue attempt is not a native audio handle.
 * Failed and completed starts stay attempted until that cue becomes ineligible,
 * but never consume a live voice slot. No failed start is queued for retry.
 */
public final class SceneMediaVoiceTracker<V> {
    public static final int MAX_VOICES = 32, MAX_PROGRAMS = 16;
    public enum Attempt { ALREADY_ATTEMPTED, SILENT, STARTED, NOT_STARTED, LIMIT_REACHED }
    private record Key(UUID token, long pass, int cue) {}
    private static final class Pass {
        final long number;
        final BitSet attempted = new BitSet(), eligible = new BitSet();
        Pass(long number) { this.number = number; }
    }
    private final Map<UUID, Pass> passes = new HashMap<>();
    private final Map<Key, V> voices = new HashMap<>();
    private final Predicate<V> active;
    private final Consumer<V> stop;

    public SceneMediaVoiceTracker(Predicate<V> active, Consumer<V> stop) {
        this.active = Objects.requireNonNull(active);
        this.stop = Objects.requireNonNull(stop);
    }

    public void beginTick() {
        passes.values().forEach(p -> p.eligible.clear());
        reap();
    }

    /** Call in source cue order, only for currently eligible audio cues. */
    public Attempt cue(UUID token, long pass, int cue, float gain, Supplier<V> start) {
        Objects.requireNonNull(token);
        Objects.requireNonNull(start);
        if (pass < 0 || cue < 0 || cue >= SceneMedia.MAX_CUES || !Float.isFinite(gain) || gain < 0 || gain > 1)
            throw new IllegalArgumentException("Media voice identity or gain");
        Pass state = passes.get(token);
        if (state != null && state.number != pass) { stopToken(token); state = null; }
        if (state == null) {
            if (passes.size() >= MAX_PROGRAMS) throw new IllegalStateException("Media program bounds");
            passes.put(token, state = new Pass(pass));
        }
        state.eligible.set(cue);
        if (state.attempted.get(cue)) return Attempt.ALREADY_ATTEMPTED;
        state.attempted.set(cue);
        if (gain == 0) return Attempt.SILENT;
        // Completion may arrive from the audio executor after beginTick.
        if (voices.size() >= MAX_VOICES) reap();
        if (voices.size() >= MAX_VOICES) return Attempt.LIMIT_REACHED;
        V voice = start.get();
        // Native play waits for channel allocation. A successful pending stream
        // is already active here; a rejected/muted start has no native handle.
        if (voice == null) return Attempt.NOT_STARTED;
        if (!active.test(voice)) { stop.accept(voice); return Attempt.NOT_STARTED; }
        voices.put(new Key(token, pass, cue), voice);
        return Attempt.STARTED;
    }

    public void endTick() {
        voices.entrySet().removeIf(e -> {
            Key key = e.getKey();
            Pass state = passes.get(key.token());
            if (state != null && state.number == key.pass() && state.eligible.get(key.cue()) && active.test(e.getValue())) return false;
            stop.accept(e.getValue());
            return true;
        });
        passes.values().removeIf(p -> {
            p.attempted.and(p.eligible);
            return p.attempted.isEmpty();
        });
    }

    private void reap() {
        voices.values().removeIf(v -> {
            if (active.test(v)) return false;
            stop.accept(v);
            return true;
        });
    }

    /** Replacement, lease expiry and scope teardown also discard attempt state. */
    public void stopToken(UUID token) {
        passes.remove(token);
        voices.entrySet().removeIf(e -> {
            if (!e.getKey().token().equals(token)) return false;
            stop.accept(e.getValue());
            return true;
        });
    }

    public void reset() {
        voices.values().forEach(stop);
        voices.clear();
        passes.clear();
    }

    public int liveVoices() { return voices.size(); }
    public int trackedPrograms() { return passes.size(); }
}
