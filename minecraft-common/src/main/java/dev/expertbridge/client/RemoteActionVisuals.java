package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.UiActionVisuals;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

/**
 * Decorative, noninteractive overlay inside the active UI; no callbacks, networking or gameplay.
 */
final class RemoteActionVisuals {
    private RemoteActionVisuals() {}

    static void render(
            GuiGraphics g,
            Font font,
            List<UiActionVisuals.Frame> frames,
            UiPresentation presentation,
            int width,
            int height) {
        if (presentation.reducedMotion()) return;
        var theme = presentation.theme();
        g.enableScissor(8, 30, Math.max(8, width - 8), Math.max(30, height - 34));
        for (var frame : frames) {
            if (Math.round(255 * frame.opacity()) < 4) continue;
            int rgb =
                    switch (frame.phase()) {
                        case PENDING -> theme.interactive();
                        case ACCEPTED -> theme.selected();
                        case REJECTED, UNRESOLVED -> theme.error();
                        case DELIVERED -> theme.muted();
                    };
            int color = (rgb & 0xffffff) | ((int) Math.round(255 * frame.opacity()) << 24);
            var p = frame.position();
            var target = frame.target();
            RemoteCanvas.line(
                    g,
                    frame.origin().x(),
                    frame.origin().y(),
                    p.x(),
                    p.y(),
                    1,
                    (color & 0xffffff) | ((int) Math.round(90 * frame.opacity()) << 24));
            String label =
                    font.plainSubstrByWidth(frame.label(), Math.max(1, Math.min(180, width - 32)));
            int
                    x =
                            (int)
                                    Math.round(
                                            Math.clamp(
                                                    p.x() - font.width(label) / 2.0,
                                                    8,
                                                    Math.max(8, width - 8 - font.width(label)))),
                    y =
                            (int)
                                    Math.round(
                                            Math.clamp(
                                                    p.y() - font.lineHeight / 2.0,
                                                    30,
                                                    Math.max(30, height - 34 - font.lineHeight)));
            g.fill(
                    x - 3,
                    y - 2,
                    x + font.width(label) + 3,
                    y + font.lineHeight + 2,
                    ((int) Math.round(220 * frame.opacity()) << 24) | (theme.panel() & 0xffffff));
            g.drawString(font, label, x, y, color);
            if (frame.phase() == UiActionVisuals.Phase.ACCEPTED) {
                int radius = 5 + (int) Math.round(frame.progress() * 9),
                        cx = (int) Math.round(target.x()),
                        cy = (int) Math.round(target.y());
                g.fill(cx - radius, cy - radius, cx + radius, cy - radius + 1, color);
                g.fill(cx - radius, cy + radius - 1, cx + radius, cy + radius, color);
                g.fill(cx - radius, cy - radius, cx - radius + 1, cy + radius, color);
                g.fill(cx + radius - 1, cy - radius, cx + radius, cy + radius, color);
            }
        }
        g.disableScissor();
    }
}
