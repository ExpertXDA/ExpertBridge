package dev.expertbridge.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Native focus, narration and keyboard activation, with ExpertBridge palette. */
public class BridgeButton extends Button {
    private final int accent;
    private dev.expertbridge.api.UiPresentation presentation =
            dev.expertbridge.api.UiPresentation.DEFAULTS;
    private boolean selected, pending, flat;
    private ComposerIcon icon;
    private float hover;
    private long iconRenderAt;

    void icon(ComposerIcon icon) { this.icon = icon; }

    public void flat(boolean value) { flat = value; }

    public void presentation(
            dev.expertbridge.api.UiPresentation value, boolean selected, boolean pending) {
        this.presentation = value;
        this.selected = selected;
        this.pending = pending;
    }

    public BridgeButton(int x, int y, int w, int h, Component label, int accent, OnPress onPress) {
        super(x, y, w, h, label, onPress, DEFAULT_NARRATION);
        this.accent = accent;
    }

    @Override
    protected void renderContents(GuiGraphics g, int mx, int my, float dt) {
        if (icon != null) {
            renderIcon(g);
            return;
        }
        if (presentation == dev.expertbridge.api.UiPresentation.DEFAULTS) {
            legacyContents(g);
            return;
        }
        var theme = presentation.theme();
        boolean focus = isHoveredOrFocused();
        if (flat) {
            int x = getX(), y = getY();
            if (focus || selected || pending) g.fill(x, y, x + width, y + height, theme.elevated());
            if (isFocused()) g.fill(x + 2, y + height - 1, x + width - 2, y + height, theme.interactive());
            var font = net.minecraft.client.Minecraft.getInstance().font;
            g.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), Math.max(1, width - 4)),
                    x + width / 2, y + (height - 8) / 2, active ? theme.text() : theme.muted());
            return;
        }
        int border =
                pending
                        ? theme.interactive()
                        : selected
                                ? theme.selected()
                                : active
                                        ? (focus ? theme.interactive() : theme.border())
                                        : theme.border();
        ArcaneSurface.frame(g, getX(), getY(), width, height, border, focus || selected || pending);
        if ((focus || selected || pending) && width >= 28) {
            g.fillGradient(
                    getX() + 7,
                    getY() + 2,
                    getX() + width - 7,
                    getY() + height - 2,
                    ArcaneSurface.alpha(border, .14),
                    ArcaneSurface.alpha(border, .02));
            ArcaneSurface.diamond(g, getX() + 7, getY() + height / 2., 2, border);
        }
        var font = net.minecraft.client.Minecraft.getInstance().font;
        String label = (pending ? "… " : "") + getMessage().getString();
        if (font.width(label) > Math.max(1, width - 6))
            label =
                    width < 28
                            ? font.plainSubstrByWidth(label, Math.max(1, width - 4))
                            : font.plainSubstrByWidth(label, Math.max(1, width - 24)) + "...";
        g.drawCenteredString(
                font,
                label,
                getX() + width / 2,
                getY() + (height - 8) / 2,
                active || pending ? theme.text() : theme.muted());
    }

    private void renderIcon(GuiGraphics graphics) {
        var theme = presentation.theme();
        long now = System.nanoTime();
        float elapsed = iconRenderAt == 0 ? 1f : Math.min(1f, (now - iconRenderAt) / 120_000_000f);
        iconRenderAt = now;
        float target = active && (isHoveredOrFocused() || selected) ? 1 : 0;
        hover = presentation.reducedMotion() ? target : hover + (target - hover) * elapsed;
        int x = getX(), y = getY();
        int fill = RemoteMediaView.blend(theme.panel(), theme.elevated(), hover);
        graphics.fill(x + 2, y + 1, x + width - 2, y + height - 1, fill);
        graphics.fill(x + 1, y + 3, x + width - 1, y + height - 3, fill);
        if (selected || isFocused()) graphics.fill(x + 5, y + height - 2, x + width - 5, y + height - 1, theme.interactive());
        int ink = active ? RemoteMediaView.blend(theme.text(), theme.interactive(), hover) : theme.muted();
        if (width >= 14 && height >= 14) icon.draw(graphics, x + (width - 14) / 2, y + (height - 14) / 2, ink);
    }

    private void legacyContents(GuiGraphics g) {
        boolean focus = isHoveredOrFocused();
        int border = active ? (focus ? accent : 0xff48465c) : 0xff34333f;
        g.fill(getX(), getY(), getX() + width, getY() + height, border);
        g.fill(
                getX() + 1,
                getY() + 1,
                getX() + width - 1,
                getY() + height - 1,
                focus ? 0xff292637 : 0xff1b1a25);
        if (focus) g.fill(getX() + 2, getY() + 3, getX() + 4, getY() + height - 3, accent);
        var font = net.minecraft.client.Minecraft.getInstance().font;
        String label = (pending ? "… " : "") + getMessage().getString();
        if (font.width(label) > width - 12)
            label = font.plainSubstrByWidth(label, Math.max(1, width - 24)) + "...";
        g.drawCenteredString(
                font,
                label,
                getX() + width / 2,
                getY() + (height - 8) / 2,
                active ? 0xfff7f4ff : 0xff767480);
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager manager) {
        if (presentation == dev.expertbridge.api.UiPresentation.DEFAULTS) {
            super.playDownSound(manager);
            return;
        }
        if (presentation.sounds() && presentation.volume() > 0)
            manager.play(
                    net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                            1,
                            (float) presentation.volume()));
    }
}
