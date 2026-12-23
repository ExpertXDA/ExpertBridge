package dev.expertbridge.client;

import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiPresentation;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.util.function.Consumer;

/** Native mouse, keyboard and narration; sends a value once the pointer gesture ends. */
final class RemoteSlider extends AbstractSliderButton {
    private final String label;
    private UiDocument.Numeric range;
    private final Consumer<String> submit;
    private boolean pointerDown;
    private double pointerStart;
    private UiPresentation presentation;
    private Font font;

    RemoteSlider(
            int x,
            int y,
            int width,
            int height,
            String label,
            UiDocument.Numeric range,
            Consumer<String> submit) {
        super(
                x,
                y,
                width,
                height,
                Component.literal(label),
                (range.value() - range.minimum()) / (range.maximum() - range.minimum()));
        this.label = label;
        this.range = range;
        this.submit = submit;
        updateMessage();
    }

    private double selected() {
        return range.snap(range.minimum() + value * (range.maximum() - range.minimum()));
    }

    void style(UiPresentation presentation, Font font) {
        this.presentation = presentation;
        this.font = font;
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mx, int my, float partialTick) {
        if (presentation == null || presentation.appearance() == null) {
            super.renderWidget(graphics, mx, my, partialTick);
            return;
        }
        var theme = presentation.theme();
        int left = getX() + 6, right = getX() + getWidth() - 6, track = getY() + getHeight() - 5;
        int marker = left + (int) Math.round((right - left) * value);
        RemoteUiAppearance.field(graphics, getX(), getY(), getWidth(), getHeight(), isFocused(), presentation);
        graphics.fill(left, track, right, track + 2, theme.border());
        graphics.fill(left, track, marker, track + 2, theme.interactive());
        RemoteUiAppearance.rounded(graphics, marker - 2, track - 2, 5, 6, 2, theme.interactive());
        RemoteUiAppearance.centered(graphics, font, getMessage().getString(), getX(), getY() + 2, getWidth(),
                active ? theme.text() : theme.muted());
    }

    static String format(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    String selectedValue() {
        return format(selected());
    }

    void serverValue(UiDocument.Numeric range) {
        if (this.range.minimum() != range.minimum()
                || this.range.maximum() != range.maximum()
                || this.range.step() != range.step()) pointerDown = false;
        this.range = range;
        double serverPosition = (range.value() - range.minimum()) / (range.maximum() - range.minimum());
        if (pointerDown) pointerStart = serverPosition;
        else restoreValue(serverPosition);
    }

    void cancelPointer() {
        if (!pointerDown) return;
        pointerDown = false;
        restoreValue(pointerStart);
    }

    private void restoreValue(double position) {
        value = position;
        updateMessage();
    }

    @Override
    protected void updateMessage() {
        if (range != null) setMessage(Component.literal(label + ": " + selectedValue()));
    }

    @Override
    protected void applyValue() {
        if (range != null) {
            double snapped = selected();
            value = (snapped - range.minimum()) / (range.maximum() - range.minimum());
        }
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean twice) {
        pointerStart = value;
        pointerDown = true;
        super.onClick(event, twice);
    }

    @Override
    public void setFocused(boolean focused) {
        if (!focused) cancelPointer();
        super.setFocused(focused);
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double dx, double dy) {
        if (pointerDown && active) super.onDrag(event, dx, dy);
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        super.onRelease(event);
        if (!pointerDown || !active) {
            cancelPointer();
            return;
        }
        pointerDown = false;
        submit.accept(selectedValue());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (active
                && canChangeValue
                && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT
                        || key == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT)) {
            double next =
                    range.snap(
                            selected()
                                    + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT
                                            ? -range.step()
                                            : range.step()));
            value = (next - range.minimum()) / (range.maximum() - range.minimum());
            updateMessage();
            submit.accept(selectedValue());
            return true;
        }
        return super.keyPressed(event);
    }
}
