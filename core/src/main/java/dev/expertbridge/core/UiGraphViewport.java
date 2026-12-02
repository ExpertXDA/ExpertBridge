package dev.expertbridge.core;

/** Pure local graph transform. It never assigns server node positions. */
public final class UiGraphViewport {
    private double zoom = 1, panX, panY;

    public double zoom() {
        return zoom;
    }

    public double x(double world) {
        return panX + world * zoom;
    }

    public double y(double world) {
        return panY + world * zoom;
    }

    public double worldX(double screen) {
        return (screen - panX) / zoom;
    }

    public double worldY(double screen) {
        return (screen - panY) / zoom;
    }

    private static double bounded(double value) {
        if (!Double.isFinite(value))
            throw new IllegalArgumentException("Nonfinite graph transform");
        return Math.clamp(value, -16384, 16384);
    }

    public void pan(double x, double y) {
        double nextX = bounded(panX + x), nextY = bounded(panY + y);
        panX = nextX;
        panY = nextY;
    }

    public void zoom(double factor, double anchorX, double anchorY) {
        if (!Double.isFinite(factor)
                || factor <= 0
                || !Double.isFinite(anchorX)
                || !Double.isFinite(anchorY))
            throw new IllegalArgumentException("Invalid graph zoom");
        double wx = worldX(anchorX), wy = worldY(anchorY);
        double nextZoom = Math.clamp(zoom * factor, .5, 2),
                nextX = bounded(anchorX - wx * nextZoom),
                nextY = bounded(anchorY - wy * nextZoom);
        zoom = nextZoom;
        panX = nextX;
        panY = nextY;
    }

    public void reset() {
        zoom = 1;
        panX = panY = 0;
    }
}
