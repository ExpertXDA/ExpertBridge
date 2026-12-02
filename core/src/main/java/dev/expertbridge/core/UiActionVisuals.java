package dev.expertbridge.core;

import dev.expertbridge.api.UiEffects;

import java.util.*;

/** Pure, clock-driven decorative feedback. There is deliberately no operation completion callback. */
public final class UiActionVisuals {
    public enum Phase {
        PENDING,
        ACCEPTED,
        REJECTED,
        DELIVERED,
        UNRESOLVED
    }

    public record Point(double x, double y) {
        public Point {
            if (!Double.isFinite(x)
                    || !Double.isFinite(y)
                    || Math.abs(x) > 65536
                    || Math.abs(y) > 65536)
                throw new IllegalArgumentException("Visual point bounds");
        }
    }

    public record Frame(
            String key,
            long sequence,
            String label,
            Phase phase,
            Point origin,
            Point position,
            Point target,
            double opacity,
            double progress,
            String message) {}

    public record Stats(
            long begun,
            long accepted,
            long rejected,
            long delivered,
            long unresolved,
            int active) {}

    private static final class Track {
        final String key;
        String label;
        final long sequence, started;
        final UiEffects.Button style;
        final Point origin;
        long phaseAt;
        Phase phase = Phase.PENDING;
        Point from;
        String target = "", message = "";

        Track(
                String key,
                long sequence,
                String label,
                UiEffects.Button style,
                Point origin,
                long now) {
            this.key = key;
            this.sequence = sequence;
            this.label = label;
            this.style = style;
            this.origin = this.from = origin;
            this.started = this.phaseAt = now;
        }
    }

    private final LinkedHashMap<String, Track> tracks = new LinkedHashMap<>();
    private long begun, accepted, rejected, delivered, unresolved;

    public boolean begin(
            String key,
            long sequence,
            String label,
            UiEffects.Button style,
            Map<String, Point> anchors,
            long now) {
        if (sequence < 0) throw new IllegalArgumentException("Negative visual sequence");
        var origin = anchors.get(key);
        if (origin == null) return false;
        if (label.codePointCount(0, label.length()) > 40)
            label = label.substring(0, label.offsetByCodePoints(0, 40)) + "…";
        tracks.remove(key);
        while (tracks.size() >= 16) tracks.remove(tracks.keySet().iterator().next());
        tracks.put(key, new Track(key, sequence, label, style, origin, now));
        begun++;
        return true;
    }

    public void caption(String key, String label) {
        var track = tracks.get(key);
        if (track != null)
            track.label =
                    label.codePointCount(0, label.length()) > 40
                            ? label.substring(0, label.offsetByCodePoints(0, 40)) + "…"
                            : label;
    }

    public boolean reply(
            String key,
            UiEffects.Reply reply,
            Map<String, Point> anchors,
            long now,
            boolean reduced) {
        var track = tracks.get(key);
        if (track == null
                || track.sequence != reply.sequence()
                || track.phase == Phase.ACCEPTED
                || track.phase == Phase.REJECTED) return false;
        track.from = frame(track, anchors, now, reduced).position();
        track.phaseAt = now;
        track.target = reply.target();
        track.message = reply.message();
        track.phase =
                reply.outcome() == UiEffects.Outcome.ACCEPTED ? Phase.ACCEPTED : Phase.REJECTED;
        if (track.phase == Phase.ACCEPTED) accepted++;
        else rejected++;
        return true;
    }

    public void transport(
            long sequence,
            boolean dispatched,
            Map<String, Point> anchors,
            long now,
            boolean reduced) {
        for (var track : tracks.values())
            if (track.sequence == sequence && track.phase == Phase.PENDING) {
                track.from = frame(track, anchors, now, reduced).position();
                track.phaseAt = now;
                track.phase = dispatched ? Phase.DELIVERED : Phase.UNRESOLVED;
                if (dispatched) delivered++;
                else unresolved++;
            }
    }

    public List<Frame> frames(Map<String, Point> anchors, long now, boolean reduced) {
        tracks.values()
                .removeIf(
                        t ->
                                now - t.started > 6000
                                        || !waiting(t.phase)
                                                && now - t.phaseAt > (reduced ? 80 : 220));
        return tracks.values().stream().map(t -> frame(t, anchors, now, reduced)).toList();
    }

    private static Frame frame(Track track, Map<String, Point> anchors, long now, boolean reduced) {
        Point preferred = anchors.get(track.target.isEmpty() ? track.style.target() : track.target);
        Point target =
                track.phase == Phase.REJECTED
                        ? anchors.getOrDefault(track.key, track.origin)
                        : preferred != null
                                ? preferred
                                : anchors.getOrDefault(track.style.fallback(), track.origin);
        double progress = reduced ? 1 : Math.clamp((double) (now - track.phaseAt) / 180, 0, 1),
                ease = progress * progress * (3 - 2 * progress);
        double arch =
                !reduced && track.phase == Phase.PENDING && progress > 0 && progress < 1
                        ? -Math.sin(progress * Math.PI) * 12
                        : 0;
        Point position =
                reduced
                        ? target
                        : new Point(
                                track.from.x() * (1 - ease) + target.x() * ease,
                                track.from.y() * (1 - ease) + target.y() * ease + arch);
        return new Frame(
                track.key,
                track.sequence,
                track.label,
                track.phase,
                track.origin,
                position,
                target,
                waiting(track.phase) ? 1 : 1 - progress,
                progress,
                track.message);
    }

    // Transport delivery is still waiting for a domain reply. Asynchronous persistence can take
    // much longer than the cosmetic transition; only an exact-sequence reply completes it.
    private static boolean waiting(Phase phase) {
        return phase == Phase.PENDING || phase == Phase.DELIVERED;
    }

    public void retain(Set<String> keys) {
        tracks.keySet().retainAll(keys);
    }

    public Stats stats() {
        return new Stats(begun, accepted, rejected, delivered, unresolved, tracks.size());
    }

    public void clear() {
        tracks.clear();
    }
}
