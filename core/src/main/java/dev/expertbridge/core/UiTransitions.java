package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;

/** Pure bounded property transitions. No tasks, input or operation callbacks. */
public final class UiTransitions {
    public record Position(double x, double y) {}

    private record Track(Position from, Position to, long start, int duration) {}

    private final Map<String, Track> tracks = new HashMap<>();

    /** New or rewrapped content takes its final layout immediately, so old hitboxes cannot cover it. */
    public static boolean canAnimateLayout(
            Map<String, UiDocument.Node> before, Map<String, UiDocument.Node> after) {
        return before.keySet().equals(after.keySet())
                && before.entrySet().stream()
                        .allMatch(
                                entry -> {
                                    var old = entry.getValue();
                                    var next = after.get(entry.getKey());
                                    return old.kind() == next.kind()
                                            && old.bounds().equals(next.bounds())
                                            && (old.kind() != UiDocument.Kind.TEXT
                                                    || old.text().equals(next.text()))
                                            && (old.kind() != UiDocument.Kind.METRIC
                                                    || old.text().equals(next.text())
                                                            && old.control()
                                                                    .equals(next.control()));
                                });
    }

    public void retarget(Map<String, Position> targets, long now, int duration) {
        if (targets.size() > 1024 || duration < 0 || duration > 500)
            throw new IllegalArgumentException("Transition budget");
        var next = new HashMap<String, Track>();
        for (var entry : targets.entrySet()) {
            var old = tracks.get(entry.getKey());
            var target = entry.getValue();
            if (!Double.isFinite(target.x) || !Double.isFinite(target.y))
                throw new IllegalArgumentException("Transition position");
            if (duration == 0) next.put(entry.getKey(), new Track(target, target, now, 0));
            else if (old != null && old.to.equals(target)) next.put(entry.getKey(), old);
            else
                next.put(
                        entry.getKey(),
                        new Track(
                                old == null ? target : sample(entry.getKey(), now),
                                target,
                                now,
                                duration));
        }
        tracks.clear();
        tracks.putAll(next);
    }

    public Position sample(String key, long now) {
        var track = tracks.get(key);
        if (track == null) return null;
        double f =
                track.duration == 0
                        ? 1
                        : Math.clamp((double) (now - track.start) / track.duration, 0, 1);
        f = f * f * (3 - 2 * f);
        return new Position(
                track.from.x + (track.to.x - track.from.x) * f,
                track.from.y + (track.to.y - track.from.y) * f);
    }

    public int size() {
        return tracks.size();
    }

    public void clear() {
        tracks.clear();
    }
}
