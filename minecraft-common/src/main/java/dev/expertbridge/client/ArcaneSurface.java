package dev.expertbridge.client;

import net.minecraft.client.gui.GuiGraphics;

/** Shared local ornament. Fixed work per frame; no world objects, tasks or network events. */
final class ArcaneSurface {
    private ArcaneSurface() {}

    static int alpha(int color, double opacity) {
        return (color & 0xffffff) | ((int) Math.clamp(Math.round(opacity * 255), 0, 255) << 24);
    }

    static void ring(
            GuiGraphics g, double x, double y, double r, double angle, int color, int count) {
        for (int i = 0; i < count; i++) {
            double a = angle + i * Math.PI * 2 / count, b = a + Math.PI * 1.55 / count;
            RemoteCanvas.line(
                    g,
                    x + Math.cos(a) * r,
                    y + Math.sin(a) * r,
                    x + Math.cos(b) * r,
                    y + Math.sin(b) * r,
                    1,
                    color);
        }
    }

    static void diamond(GuiGraphics g, double x, double y, double r, int color) {
        RemoteCanvas.line(g, x, y - r, x + r, y, 1, color);
        RemoteCanvas.line(g, x + r, y, x, y + r, 1, color);
        RemoteCanvas.line(g, x, y + r, x - r, y, 1, color);
        RemoteCanvas.line(g, x - r, y, x, y - r, 1, color);
    }

    static void frame(GuiGraphics g, int x, int y, int w, int h, int tint, boolean strong) {
        int cut = 7;
        g.fillGradient(x + cut, y, x + w - cut, y + h, 0xf2121c2c, 0xf8080e19);
        g.fill(x, y + cut, x + cut, y + h - cut, 0xf00c1421);
        g.fill(x + w - cut, y + cut, x + w, y + h - cut, 0xf00c1421);
        int edge = alpha(tint, strong ? .78 : .25), soft = alpha(tint, .08);
        g.fillGradient(x + cut, y + 1, x + w - cut, y + 14, soft, 0x00121b2a);
        RemoteCanvas.line(g, x + cut, y, x + w - cut, y, 1, edge);
        RemoteCanvas.line(g, x + cut, y + h, x + w - cut, y + h, 1, edge);
        RemoteCanvas.line(g, x, y + cut, x, y + h - cut, 1, edge);
        RemoteCanvas.line(g, x + w, y + cut, x + w, y + h - cut, 1, edge);
        RemoteCanvas.line(g, x, y + cut, x + cut, y, 1, edge);
        RemoteCanvas.line(g, x + w - cut, y, x + w, y + cut, 1, edge);
        RemoteCanvas.line(g, x, y + h - cut, x + cut, y + h, 1, edge);
        RemoteCanvas.line(g, x + w - cut, y + h, x + w, y + h - cut, 1, edge);
        for (int d : new int[] {-1, 1}) {
            int cx = d < 0 ? x : x + w;
            int cy = y + h / 2;
            diamond(g, cx, cy, 3, alpha(tint, .6));
        }
    }

    static void backdrop(
            GuiGraphics g,
            int sw,
            int sh,
            int x,
            int y,
            int w,
            int h,
            int tint,
            long elapsed,
            boolean still) {
        g.fillGradient(0, 0, sw, sh, 0xb0080b16, 0xe0040710);
        double phase = still ? 0 : elapsed * .000035, cx = x + w / 2., cy = y + h / 2.;
        for (int i = 0; i < 3; i++)
            ring(
                    g,
                    cx,
                    cy,
                    Math.min(sw, sh) * (.40 + i * .12),
                    phase * (i % 2 == 0 ? 1 : -1),
                    alpha(tint, .055),
                    48);
        for (int i = 0; i < 22; i++) {
            double t = still ? 0 : elapsed * .000012;
            double px = Math.floorMod(i * 131 + 37, 997) / 997. * sw,
                    py = ((i * 71 % 503) / 503. + t * (1 + i % 3)) % 1 * sh;
            int a = alpha(tint, .13 + .10 * Math.sin(i + (still ? 0 : elapsed * .0006)));
            g.fill((int) px, (int) py, (int) px + 1, (int) py + 1, a);
        }
        for (int i = 5; i > 0; i--)
            g.fill(x - i * 2, y - i * 2, x + w + i * 2, y + h + i * 2, 0x08000000);
        frame(g, x, y, w, h, tint, true);
        for (int d : new int[] {-1, 1}) {
            double ax = d < 0 ? x - 12 : x + w + 12;
            diamond(g, ax, cy, 6, alpha(tint, .6));
            RemoteCanvas.line(g, ax, cy - 18, ax, cy - 8, 1, alpha(tint, .3));
            RemoteCanvas.line(g, ax, cy + 8, ax, cy + 18, 1, alpha(tint, .3));
        }
    }
}
