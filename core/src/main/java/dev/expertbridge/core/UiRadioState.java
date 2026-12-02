package dev.expertbridge.core;

import dev.expertbridge.api.UiDocument;

/** Local bounded viewport; all selection values remain in the confirmed server Choice. */
public final class UiRadioState {
    private int first, lastRows = 1, lastIndex = -1;
    private String selected;

    public int first() {
        return first;
    }

    private static int index(UiDocument.Choice choice) {
        for (int i = 0; i < choice.options().size(); i++)
            if (choice.options().get(i).value().equals(choice.selected())) return i;
        return -1;
    }

    public void reconcile(UiDocument.Choice choice, int rows) {
        if (rows < 1) throw new IllegalArgumentException("Radio viewport rows");
        int index = index(choice);
        boolean wasVisible = lastIndex >= first && lastIndex < first + lastRows;
        if (!choice.selected().equals(selected)
                || wasVisible && (rows != lastRows || index != lastIndex)) {
            if (index >= 0) {
                if (index < first) first = index;
                else if (index >= first + rows) first = index - rows + 1;
            }
        }
        first = Math.clamp(first, 0, Math.max(0, choice.options().size() - rows));
        selected = choice.selected();
        lastRows = rows;
        lastIndex = index;
    }

    public void scroll(UiDocument.Choice choice, int rows, int direction) {
        reconcile(choice, rows);
        first =
                Math.clamp(
                        first + Integer.signum(direction),
                        0,
                        Math.max(0, choice.options().size() - rows));
    }

    public int at(UiDocument.Choice choice, int rows, int top, int bottom, double y) {
        if (!Double.isFinite(y) || y < top || y >= bottom || y >= top + rows * 18) return -1;
        int index = first + (int) (y - top) / 18;
        return index < choice.options().size() ? index : -1;
    }

    public static String next(UiDocument.Choice choice, int direction, boolean edge) {
        if (direction != 1 && direction != -1)
            throw new IllegalArgumentException("Radio navigation direction");
        int size = choice.options().size();
        if (size == 0) return "";
        int from = index(choice),
                candidate =
                        edge
                                ? (direction > 0 ? size - 1 : 0)
                                : from < 0 ? (direction > 0 ? 0 : size - 1) : from + direction;
        for (int count = 0; count < size; count++) {
            var option = choice.options().get(Math.floorMod(candidate, size));
            if (option.enabled()) return option.value();
            candidate += edge ? -direction : direction;
        }
        return "";
    }
}
