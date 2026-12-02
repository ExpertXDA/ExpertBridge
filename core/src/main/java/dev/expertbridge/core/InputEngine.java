package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.function.*;

/** Monotonic milliseconds. Potential chord constituents are deferred until release/hold threshold.
 * A completed chord consumes pending singles in any key order. Once a hold resolves, late chords wait for release. */
public final class InputEngine {
    public record Bound(ActionDefinition action, List<Integer> keys) {
        public Bound {
            keys = List.copyOf(keys);
        }
    }

    private static final class Press {
        long at;
        boolean hold, emitted;

        Press(long at) {
            this.at = at;
        }
    }

    private final Map<ActionId, Bound> bindings = new TreeMap<>();
    private final Set<Integer> down = new HashSet<>();
    private final Map<ActionId, Press> pressed = new HashMap<>();
    private final Map<ActionId, Long> taps = new HashMap<>();
    private final Set<ActionId> suppressed = new HashSet<>();
    private final BiConsumer<ActionId, EventType> sink;
    private final long doubleMs, holdMs;
    private long scrollStart;
    private int scrollCount;
    private double scrollRemainder;

    public InputEngine(long doubleMs, long holdMs, BiConsumer<ActionId, EventType> sink) {
        if (doubleMs < 1 || holdMs < 1) throw new IllegalArgumentException();
        this.doubleMs = doubleMs;
        this.holdMs = holdMs;
        this.sink = sink;
    }

    public void configure(Collection<Bound> next) {
        reset();
        bindings.clear();
        for (var b : next) if (!b.keys.isEmpty()) bindings.put(b.action.id(), b);
    }

    private void emit(Bound b, EventType t) {
        if (b.action.events().contains(t)) sink.accept(b.action.id(), t);
    }

    private void resolve(Bound b, Press p) {
        if (p.emitted) return;
        p.emitted = true;
        emit(
                b,
                b.keys.size() > 1 && b.action.events().contains(EventType.CHORD)
                        ? EventType.CHORD
                        : EventType.PRESS);
        var previous = taps.remove(b.action.id());
        if (previous != null && p.at - previous <= doubleMs) emit(b, EventType.DOUBLE_PRESS);
        else taps.put(b.action.id(), p.at);
    }

    public void key(int key, int action, long now) {
        if (action == 2) return;
        if (action == 0) {
            down.remove(key);
            for (var id : List.copyOf(pressed.keySet())) {
                var b = bindings.get(id);
                if (b.keys.contains(key)) {
                    var p = pressed.remove(id);
                    resolve(b, p);
                    if (!p.hold && now - p.at >= holdMs) {
                        p.hold = true;
                        emit(b, EventType.HOLD_START);
                    }
                    if (p.hold) emit(b, EventType.HOLD_END);
                    emit(b, EventType.RELEASE);
                }
            }
            suppressed.removeIf(id -> bindings.get(id).keys.contains(key));
            return;
        }
        if (action != 1 || !down.add(key)) return;
        var matches =
                bindings.values().stream()
                        .filter(b -> b.keys.contains(key) && down.containsAll(b.keys))
                        .sorted(
                                Comparator.<Bound>comparingInt(b -> b.keys.size())
                                        .reversed()
                                        .thenComparing(b -> b.action.id()))
                        .toList();
        var consumed = new HashSet<Integer>();
        for (var b : matches) {
            var id = b.action.id();
            if (suppressed.contains(id)
                    || pressed.containsKey(id)
                    || b.keys.stream().anyMatch(consumed::contains)) continue;
            if (b.keys.size() > 1) {
                boolean alreadyResolved =
                        pressed.entrySet().stream()
                                .anyMatch(
                                        e ->
                                                e.getValue().emitted
                                                        && bindings.get(e.getKey()).keys.stream()
                                                                .anyMatch(b.keys::contains));
                if (alreadyResolved) continue;
                for (var active : List.copyOf(pressed.keySet())) {
                    var old = bindings.get(active);
                    if (old.keys.size() < b.keys.size() && b.keys.containsAll(old.keys)) {
                        pressed.remove(active);
                        suppressed.add(active);
                    }
                }
                var press = new Press(now);
                pressed.put(id, press);
                resolve(b, press);
                consumed.addAll(b.keys);
            } else {
                var press = new Press(now);
                pressed.put(id, press);
                boolean potentialChord =
                        bindings.values().stream()
                                .anyMatch(
                                        other -> other.keys.size() > 1 && other.keys.contains(key));
                if (!potentialChord) resolve(b, press);
                consumed.add(key);
            }
        }
    }

    public boolean scroll(double delta, long now) {
        if (!Double.isFinite(delta) || delta == 0) return false;
        int key = delta > 0 ? -9 : -10;
        boolean claimed =
                bindings.values().stream()
                        .anyMatch(
                                b ->
                                        b.keys.contains(key)
                                                && b.keys.stream()
                                                        .allMatch(
                                                                k -> k == key || down.contains(k)));
        if (!claimed) {
            scrollRemainder = 0;
            return false;
        }
        if (now - scrollStart >= 1000) {
            scrollStart = now;
            scrollCount = 0;
        }
        scrollRemainder = Math.clamp(scrollRemainder + delta, -12, 12);
        int steps = (int) scrollRemainder;
        scrollRemainder -= steps;
        int count = Math.min(Math.abs(steps), Math.max(0, 12 - scrollCount));
        for (int i = 0; i < count; i++) {
            int wheel = steps > 0 ? -9 : -10;
            key(wheel, 1, now);
            key(wheel, 0, now);
        }
        scrollCount += count;
        return true;
    }

    public void tick(long now) {
        for (var entry : List.copyOf(pressed.entrySet())) {
            var p = entry.getValue();
            if (!p.hold && now - p.at >= holdMs) {
                var b = bindings.get(entry.getKey());
                resolve(b, p);
                p.hold = true;
                emit(b, EventType.HOLD_START);
            }
        }
        taps.entrySet().removeIf(e -> now - e.getValue() > doubleMs);
    }

    public void reset() {
        for (var entry : List.copyOf(pressed.entrySet())) {
            var b = bindings.get(entry.getKey());
            var p = entry.getValue();
            if (p.hold) emit(b, EventType.HOLD_END);
            if (p.emitted) emit(b, EventType.RELEASE);
        }
        pressed.clear();
        down.clear();
        taps.clear();
        suppressed.clear();
        scrollRemainder = 0;
    }

    public Set<ActionId> held() {
        var result = new HashSet<ActionId>();
        for (var entry : pressed.entrySet())
            if (entry.getValue().hold
                    && bindings.get(entry.getKey()).action.events().contains(EventType.HOLD_START))
                result.add(entry.getKey());
        return result;
    }
}
