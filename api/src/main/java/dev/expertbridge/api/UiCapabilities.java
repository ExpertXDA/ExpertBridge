package dev.expertbridge.api;

import java.util.*;

/** Effective negotiated catalog. A missing type must be handled by the consumer's explicit fallback. */
public record UiCapabilities(
        int schema,
        Map<UiDocument.Surface, Set<UiDocument.Kind>> components,
        int maximumWindowNodes,
        int maximumInventorySlots,
        int maximumHudNodes,
        int maximumSnapshotBytes) {
    public UiCapabilities {
        var copy = new EnumMap<UiDocument.Surface, Set<UiDocument.Kind>>(UiDocument.Surface.class);
        components.forEach((k, v) -> copy.put(k, Set.copyOf(v)));
        components = Collections.unmodifiableMap(copy);
        if (schema < 1
                || maximumWindowNodes < 1
                || maximumInventorySlots < 1
                || maximumHudNodes < 1
                || maximumSnapshotBytes < 1)
            throw new IllegalArgumentException("Invalid UI capability limits");
    }

    public boolean supports(UiDocument document) {
        var nodes = document.index().values();
        return document.minimumSchema() <= schema
                && nodes.size()
                        <= (document.surface() == UiDocument.Surface.HUD
                                ? maximumHudNodes
                                : maximumWindowNodes)
                && nodes.stream()
                                .filter(
                                        n ->
                                                n.kind() == UiDocument.Kind.ITEM_SLOT
                                                        || n.kind()
                                                                == UiDocument.Kind.READ_ONLY_SLOT)
                                .count()
                        <= maximumInventorySlots
                && nodes.stream()
                        .allMatch(
                                n ->
                                        components
                                                .getOrDefault(document.surface(), Set.of())
                                                .contains(n.kind()));
    }
}
