package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.Bone;
import dev.expertbridge.api.Visuals.Kind;
import dev.expertbridge.api.Visuals.View;

/** Camera policy is strictly local; it never changes the replicated scene. */
public final class VisualVisibility {
    private VisualVisibility() {}

    public static boolean filterOwner(
            boolean own, boolean firstPersonOption, boolean detachedCamera) {
        return own && firstPersonOption && !detachedCamera;
    }

    public static boolean visible(View view, Kind kind, boolean filtered) {
        if (view == View.FIRST_PERSON) return filtered;
        return !filtered || view == View.ALWAYS || view == View.CAMERA_SAFE && kind == Kind.RIBBON;
    }

    public static boolean playerMagicRig(ActionId asset) {
        return asset.value().startsWith("expertmagic:effects/awakening/")
                || asset.value().startsWith("expertmagic:essentia_flow_v1/");
    }

    public static boolean hiddenDuringGlide(boolean glidingMagicRig, boolean firstPersonOwner, Bone bone) {
        return glidingMagicRig && (firstPersonOwner || bone == Bone.LEFT_ARM || bone == Bone.RIGHT_ARM);
    }

    public static boolean nearCamera(
            double ax,
            double ay,
            double az,
            double bx,
            double by,
            double bz,
            double cx,
            double cy,
            double cz,
            double radius) {
        double dx = bx - ax, dy = by - ay, dz = bz - az, length = dx * dx + dy * dy + dz * dz;
        double t =
                length < 1e-12
                        ? 0
                        : Math.clamp(
                                ((cx - ax) * dx + (cy - ay) * dy + (cz - az) * dz) / length, 0, 1);
        double x = ax + dx * t - cx, y = ay + dy * t - cy, z = az + dz * t - cz;
        return x * x + y * y + z * z < radius * radius;
    }
}
