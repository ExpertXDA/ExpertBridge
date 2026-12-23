package dev.expertbridge.api;

import java.util.List;

/** An immutable display snapshot. Empty strings represent empty slots. */
public record UiItemGrid(int columns, List<String> slots) implements UiDocument.Control {
    /** A BUTTON overlay selects the underlying item without covering its model. */
    public static final String SLOT_SELECTOR = "bridge.item-grid/select/";

    public UiItemGrid {
        slots = List.copyOf(slots);
        if (columns < 1 || columns > 9 || slots.isEmpty() || slots.size() > 54
                || slots.stream().anyMatch(json -> json.length() > 4096))
            throw new IllegalArgumentException("Invalid item snapshot size");
    }

    public int rows() { return (slots.size() + columns - 1) / columns; }
}
