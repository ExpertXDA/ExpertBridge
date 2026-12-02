package dev.expertbridge.client;

import dev.expertbridge.api.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Native keyboard/focus choice with local medallion art and bounded hover interpolation. */
final class RemoteChoiceCard extends BridgeButton {
    private UiCard card;
    private UiPresentation style = UiPresentation.DEFAULTS;
    private long born = System.nanoTime() / 1_000_000, last = born;
    private double hover;
    private boolean waiting;

    RemoteChoiceCard(int x, int y, int w, int h, Component title, UiCard card, OnPress press) {
        super(x, y, w, h, title, card.tint(), press);
        this.card = card;
    }

    void document(Component title, UiCard value) {
        setMessage(title);
        if (!card.emblem().equals(value.emblem())) born = System.nanoTime() / 1_000_000;
        card = value;
    }

    @Override
    public void presentation(UiPresentation value, boolean selected, boolean pending) {
        super.presentation(value, selected, pending);
        style = value;
        waiting = pending;
    }

    @Override
    protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
        return Component.translatable(
                "gui.narrate.button",
                Component.literal(
                        getMessage().getString() + " · " + card.subtitle() + " · " + card.badge()));
    }

    @Override
    protected void renderContents(GuiGraphics g, int mx, int my, float dt) {
        g.enableScissor(getX(), getY(), getX() + width, getY() + height);
        try {
            renderCard(g, mx, my, dt);
        } finally {
            g.disableScissor();
        }
    }

    private void renderCard(GuiGraphics g, int mx, int my, float dt) {
        long now = System.nanoTime() / 1_000_000;
        double target = isHoveredOrFocused() && active || card.selected() ? 1 : 0;
        hover =
                style.reducedMotion()
                        ? target
                        : hover + (target - hover) * Math.min(1, (now - last) / 100.);
        last = now;
        if (height <= 72) {
            renderCompact(g, now);
            return;
        }
        int tint = card.tint(), x = getX(), y = getY();
        double cx = x + width / 2.,
                radius = Math.min(25, Math.min(width * .23, (height - 30) * .40));
        double cy = y + 12 + radius;
        if (card.selected() || hover > .4)
            ArcaneSurface.frame(
                    g,
                    x,
                    y,
                    width,
                    height,
                    card.selected() ? style.theme().selected() : style.theme().interactive(),
                    true);
        else {
            RemoteCanvas.line(
                    g,
                    x + 12,
                    y + height - 2,
                    x + width - 12,
                    y + height - 2,
                    1,
                    ArcaneSurface.alpha(tint, .18));
            ArcaneSurface.diamond(g, cx, y + height - 2, 2, ArcaneSurface.alpha(tint, .35));
        }
        g.fillGradient(
                x + 8,
                y + 6,
                x + width - 8,
                y + height - 6,
                ArcaneSurface.alpha(tint, .02 + hover * .08),
                0x00000000);
        double intro = style.reducedMotion() ? 1 : Math.clamp((now - born) / 280., 0, 1);
        intro = intro * intro * (3 - 2 * intro);
        double phase = style.reducedMotion() ? 0 : (now - born) * .00010;
        for (int i = 4; i > 0; i--)
            ArcaneSurface.ring(
                    g,
                    cx,
                    cy,
                    radius + i,
                    0,
                    ArcaneSurface.alpha(tint, (.018 + hover * .015) * (5 - i)),
                    32);
        ArcaneSurface.ring(
                g,
                cx,
                cy,
                radius * (.75 + .25 * intro),
                phase,
                ArcaneSurface.alpha(tint, (.55 + hover * .4) * intro),
                16);
        ArcaneSurface.ring(
                g,
                cx,
                cy,
                radius - 4,
                -phase * .8,
                ArcaneSurface.alpha(tint, .20 + hover * .25),
                8);
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2;
            ArcaneSurface.diamond(
                    g,
                    cx + Math.cos(a) * (radius + 4),
                    cy + Math.sin(a) * (radius + 4),
                    1.5,
                    ArcaneSurface.alpha(tint, .8));
        }
        int size = (int) (radius * 1.4);
        RemoteCanvas.render(
                g,
                card.emblem(),
                (int) cx - size / 2,
                (int) cy - size / 2,
                size,
                size,
                now - born,
                style.reducedMotion());
        var font = net.minecraft.client.Minecraft.getInstance().font;
        var titleLines = font.split(getMessage(), Math.max(1, width - 12));
        int lineCount = Math.min(2, titleLines.size()), labelY = (int) (cy + radius + 9);
        if (lineCount > 1) labelY = Math.min(labelY, y + height - 26);
        for (int i = 0; i < lineCount; i++) {
            var line = titleLines.get(i);
            g.drawString(
                    font,
                    line,
                    (int) cx - font.width(line) / 2,
                    labelY + i * font.lineHeight,
                    active || card.selected() ? style.theme().text() : style.theme().muted());
        }
        if (lineCount <= 1 && !card.subtitle().isBlank() && labelY + 20 < y + height)
            g.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(card.subtitle(), Math.max(1, width - 12)),
                    (int) cx,
                    labelY + 12,
                    ArcaneSurface.alpha(tint, .85));
        if (!card.badge().isBlank() && height >= 104)
            g.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(card.badge(), Math.max(1, width - 12)),
                    (int) cx,
                    y + height - 13,
                    style.theme().muted());
        if (card.selected())
            ArcaneSurface.diamond(g, x + width - 9, y + 9, 3, style.theme().selected());
        if (waiting)
            ArcaneSurface.ring(
                    g,
                    cx,
                    cy,
                    radius + 7,
                    style.reducedMotion() ? 0 : now * .002,
                    ArcaneSurface.alpha(tint, .9),
                    8);
    }

    private void renderCompact(GuiGraphics g, long now) {
        int x = getX(), y = getY(), tint = card.tint();
        double radius = Math.min(18, Math.max(9, (height - 14) / 2.)),
                cx = x + radius + 7,
                cy = y + height / 2.;
        if (card.selected() || hover > .4)
            ArcaneSurface.frame(
                    g,
                    x,
                    y,
                    width,
                    height,
                    card.selected() ? style.theme().selected() : style.theme().interactive(),
                    true);
        else
            RemoteCanvas.line(
                    g,
                    x + 7,
                    y + height - 2,
                    x + width - 7,
                    y + height - 2,
                    1,
                    ArcaneSurface.alpha(tint, .22));
        g.fillGradient(
                x + 2,
                y + 2,
                x + width - 2,
                y + height - 2,
                ArcaneSurface.alpha(tint, .025 + hover * .08),
                0);
        double phase = style.reducedMotion() ? 0 : (now - born) * .00012;
        ArcaneSurface.ring(
                g, cx, cy, radius, phase, ArcaneSurface.alpha(tint, .55 + hover * .35), 12);
        ArcaneSurface.ring(g, cx, cy, radius - 3, -phase, ArcaneSurface.alpha(tint, .22), 8);
        int size = (int) (radius * 1.45);
        RemoteCanvas.render(
                g,
                card.emblem(),
                (int) cx - size / 2,
                (int) cy - size / 2,
                size,
                size,
                now - born,
                style.reducedMotion());
        var font = net.minecraft.client.Minecraft.getInstance().font;
        int left = (int) (cx + radius + 7), available = Math.max(1, x + width - left - 8);
        var lines = font.split(getMessage(), available);
        int count = Math.min(height < 48 ? 1 : 2, lines.size()), top = y + 7;
        for (int i = 0; i < count; i++)
            g.drawString(
                    font,
                    lines.get(i),
                    left,
                    top + i * font.lineHeight,
                    active || card.selected() ? style.theme().text() : style.theme().muted());
        int subtitleY = top + count * font.lineHeight + 3;
        if (subtitleY + font.lineHeight < y + height - 10 && !card.subtitle().isBlank())
            g.drawString(
                    font,
                    font.plainSubstrByWidth(card.subtitle(), available),
                    left,
                    subtitleY,
                    ArcaneSurface.alpha(tint, .85));
        if (height >= 52 && !card.badge().isBlank())
            g.drawString(
                    font,
                    font.plainSubstrByWidth(card.badge(), available),
                    left,
                    y + height - 11,
                    style.theme().muted());
        if (card.selected())
            ArcaneSurface.diamond(g, x + width - 6, y + 6, 2, style.theme().selected());
        if (waiting)
            ArcaneSurface.ring(
                    g,
                    cx,
                    cy,
                    radius + 3,
                    style.reducedMotion() ? 0 : now * .002,
                    ArcaneSurface.alpha(tint, .9),
                    8);
    }
}
