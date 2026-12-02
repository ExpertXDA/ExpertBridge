package dev.expertbridge.client;

import dev.expertbridge.api.UiDocument;
import dev.expertbridge.core.UiRadioState;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.*;

import java.util.function.Consumer;

/**
 * One native focus target with accessible group navigation and server-confirmed exclusive
 * selection.
 */
final class RemoteRadio extends BridgeButton {
    private final Font font;
    private final UiRadioState state;
    private final Consumer<String> submit;
    private UiDocument.Choice choice;
    private String title;

    RemoteRadio(
            Font font,
            int x,
            int y,
            int width,
            int height,
            String title,
            UiDocument.Choice choice,
            UiRadioState state,
            Consumer<String> submit) {
        super(
                x,
                y,
                width,
                height,
                Component.empty(),
                0xff79dfff,
                b -> ((RemoteRadio) b).activate());
        this.font = font;
        this.state = state;
        this.submit = submit;
        document(title, choice);
    }

    private int top() {
        return getY() + (title.isBlank() ? 1 : 14);
    }

    private int rows() {
        return Math.max(1, (getY() + getHeight() - 1 - top()) / 18);
    }

    void document(String title, UiDocument.Choice choice) {
        this.title = title;
        this.choice = choice;
        state.reconcile(choice, rows());
        setMessage(Component.literal(title));
    }

    private boolean choose(String value) {
        if (!active
                || value.equals(choice.selected())
                || choice.options().stream()
                        .noneMatch(option -> option.enabled() && option.value().equals(value)))
            return false;
        submit.accept(value);
        return true;
    }

    private void activate() {
        choose(
                choice.selected().isEmpty()
                        ? UiRadioState.next(choice, -1, true)
                        : choice.selected());
    }

    private int at(double y) {
        return state.at(choice, rows(), top(), getY() + getHeight() - 1, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (active && event.button() == 0 && isMouseOver(event.x(), event.y())) {
            int index = at(event.y());
            if (index < 0 || !choice.options().get(index).enabled()) return true;
        }
        return super.mouseClicked(event, twice);
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean twice) {
        int index = at(event.y());
        if (index >= 0) choose(choice.options().get(index).value());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!active) return false;
        int key = event.key();
        if (key == 263 || key == 265 || key == 262 || key == 264 || key == 268 || key == 269) {
            int direction = key == 263 || key == 265 || key == 268 ? -1 : 1;
            if (choose(UiRadioState.next(choice, direction, key == 268 || key == 269)))
                playDownSound(net.minecraft.client.Minecraft.getInstance().getSoundManager());
            return true;
        }
        return super.keyPressed(event);
    }

    boolean scroll(double x, double y, double delta) {
        if (!active || delta == 0 || !isMouseOver(x, y) || choice.options().size() <= rows())
            return false;
        state.scroll(choice, rows(), delta > 0 ? -1 : 1);
        return true;
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        String selected =
                choice.options().stream()
                        .filter(option -> option.value().equals(choice.selected()))
                        .map(UiDocument.Option::label)
                        .findFirst()
                        .orElse(ClientBridge.text("ui_choice_empty").getString());
        return Component.translatable(
                "gui.narrate.button", ClientBridge.text("ui_radio_narration", title, selected));
    }

    @Override
    protected void renderContents(GuiGraphics g, int mx, int my, float partial) {
        int x = getX(),
                y = getY(),
                w = getWidth(),
                h = getHeight(),
                outline = !active ? 0xff34333f : isFocused() ? 0xff79dfff : 0xff48465c;
        g.fill(x, y, x + w, y + h, outline);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xff1b1a25);
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        if (!title.isBlank())
            g.drawString(
                    font,
                    font.plainSubstrByWidth(title, w - 8),
                    x + 4,
                    y + 3,
                    active ? 0xffd1b8ff : 0xff767480);
        int hover = isMouseOver(mx, my) ? at(my) : -1;
        if (choice.options().isEmpty())
            g.drawString(font, ClientBridge.text("ui_choice_empty"), x + 5, top() + 5, 0xffb9b4c9);
        for (int row = 0; row < rows() && state.first() + row < choice.options().size(); row++) {
            int index = state.first() + row, ry = top() + row * 18;
            var option = choice.options().get(index);
            boolean selected = option.value().equals(choice.selected());
            int color = active && option.enabled() ? 0xffeeeeff : 0xff767480;
            g.fill(
                    x + 1,
                    ry,
                    x + w - 1,
                    ry + 18,
                    hover == index ? 0xff292637 : selected ? 0xff242232 : 0xff1b1a25);
            int cx = x + 5, cy = ry + 5;
            g.fill(cx + 2, cy, cx + 6, cy + 1, color);
            g.fill(cx + 1, cy + 1, cx + 2, cy + 2, color);
            g.fill(cx + 6, cy + 1, cx + 7, cy + 2, color);
            g.fill(cx, cy + 2, cx + 1, cy + 6, color);
            g.fill(cx + 7, cy + 2, cx + 8, cy + 6, color);
            g.fill(cx + 1, cy + 6, cx + 2, cy + 7, color);
            g.fill(cx + 6, cy + 6, cx + 7, cy + 7, color);
            g.fill(cx + 2, cy + 7, cx + 6, cy + 8, color);
            if (selected)
                g.fill(
                        cx + 3,
                        cy + 3,
                        cx + 5,
                        cy + 5,
                        active && option.enabled() ? 0xff79dfff : 0xff767480);
            String label = option.label();
            int max = Math.max(1, w - 28);
            boolean truncated = font.width(label) > max;
            if (truncated) label = font.plainSubstrByWidth(label, Math.max(1, max - 10)) + "…";
            g.drawString(font, label, x + 18, ry + 5, color);
            if (hover == index && isMouseOver(mx, my) && truncated)
                g.setTooltipForNextFrame(
                        font.split(
                                Component.literal(option.label()),
                                Math.max(24, Math.min(240, w - 16))),
                        mx,
                        my);
        }
        if (choice.options().size() > rows()) {
            int full = rows() * 18,
                    thumb = Math.max(6, full * rows() / choice.options().size()),
                    sy =
                            top()
                                    + state.first()
                                            * (full - thumb)
                                            / (choice.options().size() - rows());
            g.fill(x + w - 3, sy, x + w - 1, sy + thumb, 0xffd1b8ff);
        }
        g.disableScissor();
    }
}
