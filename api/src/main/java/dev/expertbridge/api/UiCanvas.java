package dev.expertbridge.api;

import java.util.*;

/** Bounded local 2D data. Normalized coordinates; no entities, scripts, URLs or callbacks. */
public final class UiCanvas {
    private UiCanvas() {}

    public enum Shape {
        DOT,
        LINE,
        RING,
        PATH
    }

    public record Point(double x, double y) {
        public Point {
            finite(x, y);
            if (Math.abs(x) > 4 || Math.abs(y) > 4)
                throw new IllegalArgumentException("Canvas point limit");
        }
    }

    public record Frame(int millis, double x, double y, double scale, double opacity) {
        public Frame {
            finite(x, y, scale, opacity);
            if (millis < 0
                    || millis > 10000
                    || Math.abs(x) > 4
                    || Math.abs(y) > 4
                    || scale < .01
                    || scale > 4
                    || opacity < 0
                    || opacity > 1) throw new IllegalArgumentException("Canvas frame limit");
        }
    }

    public record Motion(List<Frame> frames, boolean loop) {
        public static final Motion STILL = new Motion(List.of(new Frame(0, 0, 0, 1, 1)), false);

        public Motion {
            frames = List.copyOf(frames);
            if (frames.isEmpty()
                    || frames.size() > 8
                    || frames.getFirst().millis() != 0
                    || loop && frames.size() < 2)
                throw new IllegalArgumentException("Canvas timeline limit");
            int previous = -1;
            for (var frame : frames) {
                if (frame.millis() <= previous)
                    throw new IllegalArgumentException("Canvas frame ordering");
                previous = frame.millis();
            }
        }

        public int duration() {
            return frames.getLast().millis();
        }

        /** Pure interpolation; elapsed time is clamped/modulo, never a scheduled callback. */
        public Frame sample(long elapsed, boolean reducedMotion) {
            if (frames.size() == 1) return frames.getFirst();
            long t =
                    reducedMotion
                            ? duration()
                            : loop
                                    ? Math.floorMod(Math.max(0, elapsed), duration())
                                    : Math.clamp(elapsed, 0, duration());
            for (int i = 1; i < frames.size(); i++) {
                var b = frames.get(i);
                if (t <= b.millis()) {
                    var a = frames.get(i - 1);
                    double f = (double) (t - a.millis()) / (b.millis() - a.millis());
                    f = f * f * (3 - 2 * f);
                    return new Frame(
                            (int) t,
                            lerp(a.x, b.x, f),
                            lerp(a.y, b.y, f),
                            lerp(a.scale, b.scale, f),
                            lerp(a.opacity, b.opacity, f));
                }
            }
            return frames.getLast();
        }
    }

    public record Mark(
            String key,
            Shape shape,
            List<Point> points,
            double radius,
            double stroke,
            int color,
            Motion motion) {
        public Mark {
            if (key == null || !key.matches("[a-zA-Z0-9_.-]{1,96}"))
                throw new IllegalArgumentException("Canvas key");
            Objects.requireNonNull(shape);
            Objects.requireNonNull(motion);
            points = List.copyOf(points);
            finite(radius, stroke);
            if (points.isEmpty()
                    || points.size() > 64
                    || radius < 0
                    || radius > 2
                    || stroke < .001
                    || stroke > .1
                    || ((shape == Shape.DOT || shape == Shape.RING) && points.size() != 1)
                    || shape == Shape.LINE && points.size() != 2
                    || shape == Shape.PATH && points.size() < 2)
                throw new IllegalArgumentException("Canvas primitive limit");
        }

        public int segments() {
            return shape == Shape.RING ? 32 : shape == Shape.DOT ? 1 : points.size() - 1;
        }
    }

    public record Scene(List<Mark> marks) implements UiDocument.Control {
        public Scene {
            marks = List.copyOf(marks);
            if (marks.size() > 64
                    || marks.stream().map(Mark::key).distinct().count() != marks.size()
                    || marks.stream().mapToInt(Mark::segments).sum() > 512)
                throw new IllegalArgumentException("Canvas scene budget");
        }
    }

    private static double lerp(double a, double b, double f) {
        return a + (b - a) * f;
    }

    private static void finite(double... values) {
        for (double value : values)
            if (!Double.isFinite(value))
                throw new IllegalArgumentException("Nonfinite canvas value");
    }
}
