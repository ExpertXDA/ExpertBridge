package dev.expertbridge.client;

import dev.expertbridge.api.UiDocument;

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
        if (!pointerDown) {
            value = (range.value() - range.minimum()) / (range.maximum() - range.minimum());
            updateMessage();
        }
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
        pointerDown = true;
        super.onClick(event, twice);
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        pointerDown = false;
        super.onRelease(event);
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
