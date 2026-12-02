package dev.expertbridge.core;

import java.util.Objects;

/** Absolute pointer gesture; release settles a final movement even if native drag callbacks were coalesced. */
public final class UiGraphPan {
    private final UiGraphViewport view;
    private double x, y;

    public UiGraphPan(UiGraphViewport view, double x, double y) {
        this.view = Objects.requireNonNull(view);
        if (!Double.isFinite(x) || !Double.isFinite(y))
            throw new IllegalArgumentException("Invalid graph pointer");
        this.x = x;
        this.y = y;
    }

    public boolean move(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y))
            throw new IllegalArgumentException("Invalid graph pointer");
        if (this.x == x && this.y == y) return false;
        view.pan(x - this.x, y - this.y);
        this.x = x;
        this.y = y;
        return true;
    }
}
