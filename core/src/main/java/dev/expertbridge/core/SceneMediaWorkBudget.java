package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;

/** Aggregate recurring-work admission for live scene-media tokens. */
public final class SceneMediaWorkBudget {
    public static final int MAX_LIVE_CUES = SceneMedia.MAX_CUES, MAX_TICK_CUES = 1024;

    private record Cost(int cues, int active) {}
    private final Map<UUID, Cost> admitted = new HashMap<>();
    private int cues, active;

    public boolean replace(UUID token, SceneMediaCueIndex index) {
        Objects.requireNonNull(token);
        Objects.requireNonNull(index);
        Cost old = admitted.get(token);
        long nextCues = (long) cues - (old == null ? 0 : old.cues()) + index.size();
        long nextActive = (long) active - (old == null ? 0 : old.active()) + index.maxActiveCues();
        if (nextCues > MAX_LIVE_CUES || nextActive > MAX_TICK_CUES) return false;
        admitted.put(token, new Cost(index.size(), index.maxActiveCues()));
        cues = (int) nextCues;
        active = (int) nextActive;
        return true;
    }

    public void remove(UUID token) {
        Cost old = admitted.remove(token);
        if (old != null) {
            cues -= old.cues();
            active -= old.active();
        }
    }

    public void clear() {
        admitted.clear();
        cues = active = 0;
    }

    public int admittedCues() { return cues; }
    public int admittedActiveCues() { return active; }
}
