package dev.expertbridge.core;

import java.util.List;
import java.util.Objects;

/** Focus after a native-widget rebuild belongs only to an instance still in the new children. */
public final class UiWidgetFocus {
    private UiWidgetFocus() {}

    public static <T> T retain(T focused, List<? extends T> widgets) {
        Objects.requireNonNull(widgets);
        if (focused == null) return null;
        // Immutable List.of/List.copyOf reject contains(null). Identity also prevents retaining
        // a removed widget merely because a replacement happens to compare equal to it.
        for (T widget : widgets) if (widget == focused) return focused;
        return null;
    }
}
