package dev.expertbridge.core;

import java.util.ArrayDeque;

/** Smooths authoritative server-tick samples without predicting ticks the server has not sent. */
public final class AnimationTickTimeline {
    private static final int CAPACITY = 8;
    private static final long MIN_DELAY_MS = 50;
    private static final long MAX_DELAY_MS = 1000;
    private final ArrayDeque<AnimationWire.TickClock> samples = new ArrayDeque<>(CAPACITY);
    private double lastValue;
    private boolean sampled;

    public void clear() {
        samples.clear();
        sampled = false;
        lastValue = 0;
    }

    public void accept(AnimationWire.TickClock tick) {
        AnimationWire.TickClock previous = samples.peekLast();
        if (previous != null && (tick.tickTime() <= previous.tickTime()
                || tick.sampled() < previous.sampled())) return;
        if (samples.size() == CAPACITY) samples.removeFirst();
        samples.addLast(tick);
    }

    public double sample(long time) {
        if (samples.isEmpty()) return 0;
        long delay = MIN_DELAY_MS;
        AnimationWire.TickClock previous = null;
        for (AnimationWire.TickClock next : samples) {
            if (previous != null) {
                double interval = (double) next.sampled() - previous.sampled();
                if (interval > delay) delay = (long) Math.min(MAX_DELAY_MS, interval);
            }
            previous = next;
        }
        double target = (double) time - delay;
        previous = null;
        double value = 0;
        for (AnimationWire.TickClock next : samples) {
            if (next.sampled() > target) {
                value = previous == null ? next.tickTime()
                        : previous.tickTime() + (target - previous.sampled())
                                / ((double) next.sampled() - previous.sampled())
                                * (next.tickTime() - previous.tickTime());
                break;
            }
            previous = next;
        }
        if (previous == samples.peekLast()) value = previous.tickTime();
        // A growing buffer may move the interpolation target backwards. Never rewind an animation.
        if (sampled) value = Math.max(lastValue, value);
        lastValue = value;
        sampled = true;
        return value;
    }
}
