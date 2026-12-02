package dev.expertbridge.core;

/** Pure local interpolation. No action sender, world state or completion callback. */
public final class UiAimMotion {
    public record Frame(double pitch, double yaw, double weight) {}

    private long last = -1;
    private double pitch, yaw, weight;

    public Frame sample(
            double x, double y, boolean visible, long now, int millis, boolean reduced) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || now < 0 || millis < 0 || millis > 500)
            throw new IllegalArgumentException("Invalid aim sample");
        // Preserve the screen ray's slope at distant anchors; clipping axes separately changes it.
        double shrink = Math.max(1, Math.max(Math.abs(x), Math.abs(y)) / 3);
        x /= shrink;
        y /= shrink;
        double targetPitch =
                visible
                        ? Math.clamp(-Math.PI / 2 + Math.atan2(y, Math.sqrt(1 + x * x)), -2.6, .2)
                        : 0;
        double targetYaw = visible ? Math.clamp(-Math.atan2(x, 1), -1.3, 1.3) : 0;
        long step = last < 0 ? 0 : Math.clamp(now - last, 0, 100);
        last = now;
        double blend = reduced || millis == 0 ? 1 : 1 - Math.exp(-step / Math.max(1, millis / 3.));
        pitch += (targetPitch - pitch) * blend;
        yaw += (targetYaw - yaw) * blend;
        weight += ((visible ? 1 : 0) - weight) * blend;
        return new Frame(pitch, yaw, weight);
    }
}
