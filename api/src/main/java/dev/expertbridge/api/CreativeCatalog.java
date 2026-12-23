package dev.expertbridge.api;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/** Publishes server-owned creative tabs for clients that support them. */
public interface CreativeCatalog {
    record Entry(ActionId id, ItemStores.Item preview, Function<UUID, ItemStores.Item> create) {
        public Entry {
            Objects.requireNonNull(id);
            Objects.requireNonNull(preview);
            Objects.requireNonNull(create);
        }
    }

    /** The icon can name a tab entry to display its preview, or name a native item. */
    record Tab(ActionId id, String title, ActionId icon, List<Entry> entries) {
        public Tab {
            Objects.requireNonNull(id);
            Objects.requireNonNull(title);
            Objects.requireNonNull(icon);
            entries = List.copyOf(entries);
            if (title.isBlank() || title.length() > 80 || entries.isEmpty())
                throw new IllegalArgumentException("Invalid creative tab");
        }
    }

    /** A preview is used for rendering only. create runs on the authoritative server thread. */
    Subscription register(String pluginName, List<Tab> tabs);
}
