package dev.expertbridge.client;

import dev.expertbridge.api.UiDocument;
import dev.expertbridge.core.UiDropdownState;

import net.minecraft.client.gui.Font;
import dev.expertbridge.api.UiPresentation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.*;

import java.util.function.*;

/**
 * Native focus/activation with a bounded overlay popup; only confirmed values come from the server.
 */
final class RemoteDropdown extends BridgeButton {
    private final Font font;
    private UiPresentation appearance;

    void appearance(UiPresentation style) { appearance = style.appearance() == null ? null : style; }
    private final UiDropdownState state;
    private final Runnable opening;
    private final Consumer<String> submit;
    private final BooleanSupplier rebuilding;
    private final int left, top, right, bottom;
    private UiDocument.Choice choice;
    private String title;

    RemoteDropdown(
            Font font,
            int x,
            int y,
            int width,
            int height,
            String title,
            UiDocument.Choice choice,
            UiDropdownState state,
            int left,
            int top,
            int right,
            int bottom,
            Runnable opening,
            Consumer<String> submit,
            BooleanSupplier rebuilding) {
        super(
                x,
                y,
                width,
                height,
                Component.empty(),
                0xff79dfff,
                b -> ((RemoteDropdown) b).toggle());
        this.font = font;
        this.state = state;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.opening = opening;
        this.submit = submit;
        this.rebuilding = rebuilding;
        document(title, choice);
    }

    void document(String title, UiDocument.Choice choice) {
        this.title = title;
        this.choice = choice;
        state.reconcile(choice);
        String label = fullLabel();
        setMessage(
                Component.literal(
                        font.width(label) > getWidth() - 28
                                ? font.plainSubstrByWidth(label, Math.max(1, getWidth() - 40)) + "…"
                                : label));
    }

    private String fullLabel() {
        String selected =
                choice.options().stream()
                        .filter(option -> option.value().equals(choice.selected()))
                        .map(UiDocument.Option::label)
                        .findFirst()
                        .orElse(
                                ClientBridge.text(
                                                choice.options().isEmpty()
                                                        ? "ui_choice_empty"
                                                        : "ui_choice_select")
                                        .getString());
        return title.isBlank() ? selected : title + ": " + selected;
    }

    private void toggle() {
        if (!active) return;
        if (state.open()) state.close();
        else {
            opening.run();
            state.open(choice);
        }
    }

    boolean open() {
        return state.open();
    }

    void closePopup() {
        state.close();
    }

    private UiDropdownState.Popup popup() {
        return state.layout(
                choice, getX(), getY(), getWidth(), getHeight(), left, top, right, bottom);
    }

    private void choose(String value) {
        if (!active
                || choice.options().stream()
                        .noneMatch(option -> option.enabled() && option.value().equals(value)))
            return;
        state.close();
        submit.accept(value);
    }

    void pointerMoved(double x, double y) {
        state.pointerMoved(choice, popup(), x, y);
        if (Boolean.getBoolean("expertbridge.lab") && state.open())
            com.mojang.logging.LogUtils.getLogger()
                    .info("UI_CHOICE_POINTER x={} y={} highlighted={}", x, y, state.highlighted());
    }

    boolean popupClick(double x, double y, int button) {
        var popup = popup();
        if (popup == null || !popup.contains(x, y)) return false;
        int index = popup.index(x, y);
        if (button == 0 && index >= 0 && index < choice.options().size()) {
            var option = choice.options().get(index);
            state.highlight(choice, index);
            if (option.enabled()) choose(option.value());
        }
        return true;
    }

    boolean popupScroll(double x, double y, double delta) {
        var popup = popup();
        if (popup == null || delta == 0 || !popup.contains(x, y) && !isMouseOver(x, y))
            return false;
        state.scroll(choice, popup, delta > 0 ? -1 : 1);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!active) return false;
        int key = event.key();
        if (Boolean.getBoolean("expertbridge.lab"))
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "UI_CHOICE_KEY key={} highlighted={} open={}",
                            key,
                            state.highlighted(),
                            state.open());
        if (key == 256 && state.open()) {
            state.close();
            return true;
        }
        if (key == 265 || key == 264 || key == 268 || key == 269) {
            if (!state.open()) {
                opening.run();
                state.open(choice);
            } else if (key == 265 || key == 264) state.move(choice, key == 264 ? 1 : -1, false);
            if (key == 268 || key == 269) state.move(choice, key == 269 ? 1 : -1, true);
            return true;
        }
        if (state.open() && (key == 257 || key == 335 || key == 32)) {
            choose(state.highlighted());
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused && state != null && (rebuilding == null || !rebuilding.getAsBoolean()))
            state.close();
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        String option =
                state != null && state.open()
                        ? choice.options().stream()
                                .filter(value -> value.value().equals(state.highlighted()))
                                .map(UiDocument.Option::label)
                                .findFirst()
                                .orElse("")
                        : "";
        return Component.translatable(
                "gui.narrate.button",
                ClientBridge.text("ui_choice_narration", fullLabel(), option));
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int x, int y, float partial) {
        super.renderContents(graphics, x, y, partial);
        if (appearance != null) {
            int arrowX = getX() + getWidth() - 9, arrowY = getY() + getHeight() / 2;
            int ink = active ? appearance.theme().interactive() : appearance.theme().muted();
            RemoteCanvas.line(graphics, arrowX - 2, arrowY - 1, arrowX, arrowY + 1, 1, ink);
            RemoteCanvas.line(graphics, arrowX, arrowY + 1, arrowX + 2, arrowY - 1, 1, ink);
            return;
        }
        graphics.drawString(
                font,
                "▾",
                getX() + getWidth() - 11,
                getY() + (getHeight() - 8) / 2,
                active ? 0xffd1b8ff : 0xff767480);
    }

    void renderPopup(GuiGraphics graphics, int mx, int my) {
        var popup = popup();
        if (popup == null) return;
        var theme = appearance == null ? UiPresentation.DEFAULT : appearance.theme();
        graphics.enableScissor(left, top, right, bottom);
        graphics.fill(
                popup.x(),
                popup.y(),
                popup.x() + popup.width(),
                popup.y() + popup.height(),
                theme.interactive());
        int hover = popup.index(mx, my);
        for (int row = 0; row < popup.rows(); row++) {
            int index = popup.first() + row;
            var option = choice.options().get(index);
            int y = popup.y() + 1 + row * 18;
            boolean highlighted = option.value().equals(state.highlighted()),
                    selected = option.value().equals(choice.selected());
            graphics.fill(
                    popup.x() + 1,
                    y,
                    popup.x() + popup.width() - 1,
                    y + 18,
                    highlighted ? theme.elevated() : theme.panel());
            if (selected) graphics.fill(popup.x() + 2, y + 2, popup.x() + 4, y + 16, theme.interactive());
            String label = option.label();
            int max = Math.max(1, popup.width() - 18);
            boolean truncated = font.width(label) > max;
            if (truncated) label = font.plainSubstrByWidth(label, Math.max(1, max - 10)) + "…";
            graphics.drawString(
                    font, label, popup.x() + 7, y + 5, option.enabled() ? theme.text() : theme.muted(), appearance == null);
            if (hover == index && truncated)
                graphics.setTooltipForNextFrame(
                        font.split(
                                Component.literal(option.label()),
                                Math.max(24, Math.min(240, right - left - 16))),
                        mx,
                        my);
        }
        if (choice.options().size() > popup.rows()) {
            int height = popup.rows() * 18,
                    thumb = Math.max(8, height * popup.rows() / choice.options().size()),
                    y =
                            popup.y()
                                    + 1
                                    + popup.first()
                                            * (height - thumb)
                                            / (choice.options().size() - popup.rows());
            graphics.fill(
                    popup.x() + popup.width() - 3,
                    y,
                    popup.x() + popup.width() - 1,
                    y + thumb,
                    0xffd1b8ff);
        }
        graphics.disableScissor();
    }
}
