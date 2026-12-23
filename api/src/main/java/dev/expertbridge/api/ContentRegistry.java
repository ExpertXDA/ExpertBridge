package dev.expertbridge.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Server-thread index of content definitions registered through the typed services. */
public interface ContentRegistry {
    enum Kind { BLOCK, MOB, BLUEPRINT, NETWORK, ITEM, MODEL_PACK }

    record Entry(ActionId id, String owner, Kind kind, long revision) {
        public Entry {
            Objects.requireNonNull(id);
            Objects.requireNonNull(owner);
            Objects.requireNonNull(kind);
            if (owner.isBlank() || revision < 1) throw new IllegalArgumentException("Invalid content definition");
        }
    }

    Optional<Entry> find(ActionId id);

    /** Detached snapshot in ID order. */
    List<Entry> entries();
}
