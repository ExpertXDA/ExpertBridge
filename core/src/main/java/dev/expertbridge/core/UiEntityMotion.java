package dev.expertbridge.core;

import dev.expertbridge.api.UiEntityPreview;

/** Bounded, interruptible local scene clock. It cannot emit actions or successful receipts. */
public final class UiEntityMotion {
    public record Frame(
            double bodyYaw,
            double headYaw,
            double pitch,
            double gesture,
            double phase,
            UiEntityPreview.State state) {}

    private UiEntityPreview.State cue = UiEntityPreview.State.IDLE;
    private long revision = -1, started, last = -1;
    private double body, head, pitch;

    public Frame sample(
            UiEntityPreview value, double targetX, double targetY, long now, boolean reduced) {
        if (!Double.isFinite(targetX) || !Double.isFinite(targetY) || now < 0)
            throw new IllegalArgumentException("Invalid local scene time/target");
        if (revision != value.revision() || cue != value.state()) {
            revision = value.revision();
            cue = value.state();
            started = now;
        }
        long elapsed = Math.max(0, now - started),
                step = last < 0 ? 0 : Math.clamp(now - last, 0, 100);
        last = now;
        double yaw = Math.clamp(targetX, -1, 1) * 32, vertical = Math.clamp(targetY, -1, 1) * 20;
        double targetBody = cue == UiEntityPreview.State.TURN ? yaw * .65 : yaw * .23;
        double blend = 1 - Math.exp(-step / 125.);
        if (reduced) {
            body = 0;
            head = 0;
            pitch = 0;
        } else {
            body += (targetBody - body) * blend;
            head += (yaw - head) * blend;
            pitch += (vertical - pitch) * blend;
        }
        boolean transientCue =
                switch (cue) {
                    case POINT, CAST_PREVIEW, INSPECT, ACCEPT, REJECT, RITUAL -> true;
                    default -> false;
                };
        double progress =
                Math.clamp(elapsed / (cue == UiEntityPreview.State.RITUAL ? 1800. : 850.), 0, 1);
        double gesture = reduced || !transientCue ? 0 : Math.sin(Math.PI * progress);
        var state = transientCue && progress >= 1 ? UiEntityPreview.State.RETURN_IDLE : cue;
        return new Frame(body, head, pitch, gesture, reduced ? 0 : now * .001, state);
    }
}
