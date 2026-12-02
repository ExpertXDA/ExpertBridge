package dev.expertbridge.core;

import dev.expertbridge.api.UiDocument;

/** Bounded local popup state; confirmed selection remains in the server document. */
public final class UiDropdownState {
    public record Popup(int x, int y, int width, int rows, int first) {
        public int height() {
            return rows * 18 + 2;
        }

        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + height();
        }

        public int index(double mx, double my) {
            return contains(mx, my) && my >= y + 1 && my < y + height() - 1
                    ? first + (int) (my - y - 1) / 18
                    : -1;
        }
    }

    private boolean open;
    private int first;
    private String highlighted = "";
    private double pointerX = Double.NaN, pointerY = Double.NaN;

    public boolean open() {
        return open;
    }

    public void close() {
        open = false;
    }

    public String highlighted() {
        return highlighted;
    }

    public void open(UiDocument.Choice choice) {
        open = !choice.options().isEmpty();
        first = 0;
        highlighted = choice.selected();
        reconcile(choice);
    }

    public void reconcile(UiDocument.Choice choice) {
        if (choice.options().isEmpty()) {
            close();
            highlighted = "";
            first = 0;
            return;
        }
        if (choice.options().stream().noneMatch(option -> option.value().equals(highlighted)))
            highlighted =
                    choice.options().stream()
                            .filter(UiDocument.Option::enabled)
                            .findFirst()
                            .orElse(choice.options().getFirst())
                            .value();
        first = Math.clamp(first, 0, choice.options().size() - 1);
    }

    private int index(UiDocument.Choice choice) {
        for (int i = 0; i < choice.options().size(); i++)
            if (choice.options().get(i).value().equals(highlighted)) return i;
        return 0;
    }

    public void highlight(UiDocument.Choice choice, int index) {
        if (index >= 0 && index < choice.options().size())
            highlighted = choice.options().get(index).value();
    }

    /** Native screens can repeat mouseMoved for a stationary pointer. That must not undo keyboard navigation. */
    public void pointerMoved(UiDocument.Choice choice, Popup popup, double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || x == pointerX && y == pointerY) return;
        pointerX = x;
        pointerY = y;
        if (popup != null) {
            int index = popup.index(x, y);
            if (index >= 0) highlight(choice, index);
        }
    }

    public void move(UiDocument.Choice choice, int direction, boolean edge) {
        if (choice.options().isEmpty()) return;
        int selected =
                edge
                        ? (direction > 0 ? choice.options().size() - 1 : 0)
                        : index(choice) + direction;
        for (int count = 0; count < choice.options().size(); count++) {
            int next = Math.floorMod(selected, choice.options().size());
            if (choice.options().get(next).enabled()) {
                highlighted = choice.options().get(next).value();
                return;
            }
            selected += edge ? -direction : direction;
        }
    }

    public Popup layout(
            UiDocument.Choice choice,
            int x,
            int y,
            int width,
            int headerHeight,
            int left,
            int top,
            int right,
            int bottom) {
        if (!open || choice.options().isEmpty() || right <= left) return null;
        int below = Math.max(0, bottom - y - headerHeight - 2),
                above = Math.max(0, y - top - 2),
                wanted = Math.min(8, choice.options().size()) * 18 + 2;
        boolean up = below < wanted && above > below;
        int available = up ? above : below,
                rows = Math.min(Math.min(8, choice.options().size()), (available - 2) / 18);
        if (rows < 1) {
            close();
            return null;
        }
        int selected = index(choice);
        first =
                Math.clamp(
                        first,
                        Math.max(0, selected - rows + 1),
                        Math.min(selected, Math.max(0, choice.options().size() - rows)));
        int popupWidth = Math.min(width, right - left),
                px = Math.clamp(x, left, right - popupWidth),
                height = rows * 18 + 2,
                py = up ? y - height - 2 : y + headerHeight + 2;
        return new Popup(px, py, popupWidth, rows, first);
    }

    public void scroll(UiDocument.Choice choice, Popup popup, int direction) {
        if (popup == null || direction == 0) return;
        first =
                Math.clamp(
                        first + direction, 0, Math.max(0, choice.options().size() - popup.rows()));
        int index = index(choice);
        if (index < first || index >= first + popup.rows()) highlight(choice, first);
    }
}
