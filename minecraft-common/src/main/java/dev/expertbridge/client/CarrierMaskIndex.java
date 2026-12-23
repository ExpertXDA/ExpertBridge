package dev.expertbridge.client;

import java.util.HashMap;
import java.util.Map;

/** Render-thread mask updates. Extra counts exist only when projections overlap. */
final class CarrierMaskIndex<P, S> {
    private final Map<P, S> states = new HashMap<>();
    private final Map<P, Integer> shared = new HashMap<>();

    boolean retain(P position, S state) {
        var previous = states.put(position, state);
        if (previous != null) shared.compute(position, (key, count) -> count == null ? 2 : count + 1);
        return previous != state;
    }

    boolean replace(P position, S state) {
        return states.put(position, state) != state;
    }

    boolean release(P position) {
        var count = shared.get(position);
        if (count == null) return states.remove(position) != null;
        if (count == 2) shared.remove(position);
        else shared.put(position, count - 1);
        return false;
    }

    Map<P, S> states() { return states; }

    void clear() {
        states.clear();
        shared.clear();
    }
}
