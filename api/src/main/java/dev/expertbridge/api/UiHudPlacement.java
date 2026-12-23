package dev.expertbridge.api;

import java.util.Objects;

/** Opt-in viewport for a HUD document. Higher priorities take the first available space. */
public record UiHudPlacement(Anchor anchor, int priority, int width, int height, int margin, Position position) {
    public static final int SCHEMA = 41;
    public static final int POSITION_SCHEMA = 46;

    public enum Anchor { TOP_LEFT, TOP_CENTER, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }

    /** Percentage along the usable horizontal and vertical travel of the HUD rectangle. */
    public record Position(int x, int y) {
        public Position {
            if (x < 0 || x > 100 || y < 0 || y > 100) throw new IllegalArgumentException("Invalid HUD position");
        }
    }

    public UiHudPlacement(Anchor anchor, int priority, int width, int height, int margin) {
        this(anchor, priority, width, height, margin, null);
    }

    public UiHudPlacement {
        Objects.requireNonNull(anchor);
        if (priority < -128 || priority > 127 || width < 16 || width > 512
                || height < 10 || height > 256 || margin < 0 || margin > 64)
            throw new IllegalArgumentException("Invalid HUD placement bounds");
    }
}
