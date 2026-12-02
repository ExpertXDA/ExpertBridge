package dev.expertbridge.core;

import java.util.*;

/** Bounded numeric presentation tracks; the confirmed value remains separate. */
public final class UiScalarTransitions {
    private record Track(double from, double to, long started, int duration) {}

    private final Map<String, Track> tracks = new HashMap<>();

    public void target(String key, double value, long now, int duration) {
        if (!Double.isFinite(value)
                || duration < 0
                || duration > 500
                || !tracks.containsKey(key) && tracks.size() >= 1024)
            throw new IllegalArgumentException("Numeric transition budget");
        var old = tracks.get(key);
        if (duration == 0 || old == null) tracks.put(key, new Track(value, value, now, 0));
        else if (old.to() != value)
            tracks.put(key, new Track(sample(key, now), value, now, duration));
    }

    public double sample(String key, long now) {
        var t = Objects.requireNonNull(tracks.get(key));
        double f =
                t.duration() == 0
                        ? 1
                        : Math.clamp((double) (now - t.started()) / t.duration(), 0, 1);
        f = f * f * (3 - 2 * f);
        double value = t.from() * (1 - f) + t.to() * f;
        return Double.isFinite(value) ? value : t.to();
    }

    public boolean moving(String key, long now) {
        var t = tracks.get(key);
        return t != null && t.from() != t.to() && now - t.started() < t.duration();
    }

    public void retain(Set<String> keys) {
        tracks.keySet().retainAll(keys);
    }

    public void clear() {
        tracks.clear();
    }
}
