package dev.expertbridge.api;

/** Logical pixel insets on a column/panel. Reflow measures its content inside this box. */
public record UiInsets(int left, int top, int right, int bottom, int gap)
        implements UiDocument.Control {
    public UiInsets {
        if (left < 0 || left > 32 || top < 0 || top > 32 || right < 0 || right > 32 || bottom < 0
                || bottom > 32 || gap < 0 || gap > 24)
            throw new IllegalArgumentException("UI inset budget");
    }
}
