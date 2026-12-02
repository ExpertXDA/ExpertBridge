package dev.expertbridge.client;

import dev.expertbridge.api.UiCanvas;

import net.minecraft.client.gui.GuiGraphics;

/** Paints only local normalized primitives. A timeline has no event/command completion hook. */
final class RemoteCanvas {
    private RemoteCanvas() {}

    static void render(
            GuiGraphics g,
            UiCanvas.Scene scene,
            int x,
            int y,
            int width,
            int height,
            long elapsed,
            boolean reducedMotion) {
        double unit = Math.min(width, height);
        for (var mark : scene.marks()) {
            var frame = mark.motion().sample(elapsed, reducedMotion);
            int alpha = (int) Math.round((mark.color() >>> 24) * frame.opacity());
            if (alpha == 0) continue;
            int color = (mark.color() & 0xffffff) | (alpha << 24);
            double stroke = Math.max(1, mark.stroke() * unit);
            var first = mark.points().getFirst();
            double cx = x + (first.x() + frame.x()) * width,
                    cy = y + (first.y() + frame.y()) * height;
            if (mark.shape() == UiCanvas.Shape.DOT) {
                int radius = Math.max(1, (int) Math.round(mark.radius() * unit * frame.scale()));
                g.fill(
                        (int) cx - radius,
                        (int) cy - radius,
                        (int) cx + radius + 1,
                        (int) cy + radius + 1,
                        color);
            } else if (mark.shape() == UiCanvas.Shape.RING) {
                double radius = mark.radius() * unit * frame.scale();
                for (int i = 0; i < 32; i++) {
                    double a = i * Math.PI / 16, b = (i + 1) * Math.PI / 16;
                    line(
                            g,
                            cx + Math.cos(a) * radius,
                            cy + Math.sin(a) * radius,
                            cx + Math.cos(b) * radius,
                            cy + Math.sin(b) * radius,
                            stroke,
                            color);
                }
            } else
                for (int i = 1; i < mark.points().size(); i++) {
                    var a = mark.points().get(i - 1);
                    var b = mark.points().get(i);
                    line(
                            g,
                            x
                                    + (first.x() + (a.x() - first.x()) * frame.scale() + frame.x())
                                            * width,
                            y
                                    + (first.y() + (a.y() - first.y()) * frame.scale() + frame.y())
                                            * height,
                            x
                                    + (first.x() + (b.x() - first.x()) * frame.scale() + frame.x())
                                            * width,
                            y
                                    + (first.y() + (b.y() - first.y()) * frame.scale() + frame.y())
                                            * height,
                            stroke,
                            color);
                }
        }
    }

    static void line(
            GuiGraphics g, double x1, double y1, double x2, double y2, double stroke, int color) {
        double dx = x2 - x1, dy = y2 - y1, length = Math.hypot(dx, dy);
        if (length < .001) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x1, (float) y1);
        pose.rotate((float) Math.atan2(dy, dx));
        g.fill(
                0,
                -Math.max(1, (int) Math.ceil(stroke / 2)),
                Math.max(1, (int) Math.ceil(length)),
                Math.max(1, (int) Math.ceil(stroke / 2)),
                color);
        pose.popMatrix();
    }
}
