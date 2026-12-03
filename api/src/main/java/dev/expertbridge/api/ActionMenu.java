package dev.expertbridge.api;

import java.util.List;
import java.util.Objects;

/** Local copy or a named server request attached to a measured row. */
public record ActionMenu(List<Item> items) {
    public ActionMenu {
        items = List.copyOf(items);
        if (items.size() > 8 || items.stream().map(Item::key).distinct().count() != items.size())
            throw new IllegalArgumentException("Invalid action menu");
    }

    public record Item(String key, String label, boolean enabled, ActionId action) {
        public Item {
            UiDocument.requireOpaqueKey(key);
            Objects.requireNonNull(label);
            if (label.isBlank() || label.length() > 96) throw new IllegalArgumentException("Invalid menu label");
        }

        public boolean localCopy() { return action == null; }
    }
}
