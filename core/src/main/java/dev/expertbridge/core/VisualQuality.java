package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import java.util.Locale;

/** Client-only detail policy. Effects under the namespace-independent effects/ path opt in to detail culling. */
public final class VisualQuality {
    private VisualQuality() {}

    public enum Profile {
        LOW(40, 12, 0, 96), MEDIUM(48, 24, 12, 192), HIGH(64, 40, 24, 384), ULTRA(64, 56, 40, 768);
        public final double distance, detailDistance, moteDistance;
        public final int secondaryNodes;
        Profile(double distance, double detailDistance, double moteDistance, int secondaryNodes) {
            this.distance = distance;
            this.detailDistance = detailDistance;
            this.moteDistance = moteDistance;
            this.secondaryNodes = secondaryNodes;
        }
        public static Profile parse(String value) {
            try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
            catch (RuntimeException invalid) { return HIGH; }
        }
    }

    public static boolean applies(ActionId asset) {
        return asset.value().substring(asset.value().indexOf(':') + 1).startsWith("effects/");
    }

    /** Names explicitly mark disposable decorative nodes; every other node remains essential. */
    public static boolean secondary(String node) {
        return node.startsWith("detail_") || node.startsWith("mote_");
    }

    /** A viewer inside a large phenomenon must still see its essential boundary. */
    public static double surfaceDistance(double centerDistance, double radius) {
        if (!Double.isFinite(centerDistance) || !Double.isFinite(radius) || centerDistance < 0 || radius < 0)
            return Double.POSITIVE_INFINITY;
        return Math.max(0, centerDistance - radius);
    }

    public static boolean visible(Profile profile, String node, double distance, int secondaryUsed, double detail) {
        if (!Double.isFinite(distance) || distance < 0 || distance > profile.distance) return false;
        if (!secondary(node)) return true;
        if (secondaryUsed >= Math.floor(profile.secondaryNodes * clamp(detail))) return false;
        if (node.startsWith("mote_")) return profile.moteDistance > 0 && distance <= profile.moteDistance;
        return distance <= profile.detailDistance;
    }

    public static double clamp(double value) { return Double.isFinite(value) ? Math.max(0, Math.min(1, value)) : 1; }
}
