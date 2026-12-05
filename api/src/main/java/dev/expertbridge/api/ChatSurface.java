package dev.expertbridge.api;

import java.util.Objects;
import java.util.Map;

/** A toolbar in the reserved gap above the standard chat input. */
public record ChatSurface(Anchor anchor, String windowButton, Map<String, MediaView> entryMedia, Map<String, String> entryItems) implements UiDocument.Control {
    public static final int INLINE_SCHEMA = 39;
    public static final String INLINE = "bridge.chat-toolbar/inline/1";
    public static final String SPLIT_TOOLBAR = "bridge.chat-toolbar/split/1";

    public ChatSurface(Anchor anchor) { this(anchor, "", Map.of()); }
    public ChatSurface(Anchor anchor, String windowButton) { this(anchor, windowButton, Map.of()); }
    public ChatSurface(Anchor anchor, String windowButton, Map<String, MediaView> entryMedia) {
        this(anchor, windowButton, entryMedia, Map.of());
    }

    public ChatSurface {
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(windowButton);
        if (!windowButton.isEmpty()) UiDocument.requireOpaqueKey(windowButton);
        entryMedia = Map.copyOf(entryMedia);
        if (entryMedia.size() > 16) throw new IllegalArgumentException("Chat media registration budget");
        entryMedia.keySet().forEach(UiDocument::requireOpaqueKey);
        entryItems = Map.copyOf(entryItems);
        if (entryItems.size() > 16 || entryItems.values().stream().anyMatch(value -> value.isBlank() || value.length() > 4096))
            throw new IllegalArgumentException("Invalid chat item registration");
        entryItems.keySet().forEach(UiDocument::requireOpaqueKey);
    }

    public enum Anchor { LEFT, RIGHT }
}
