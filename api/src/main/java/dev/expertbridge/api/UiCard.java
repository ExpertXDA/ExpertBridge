package dev.expertbridge.api;

import java.util.Objects;

/** A native, focusable illustrated choice. All art is bounded local vector data. */
public record UiCard(
        String subtitle, String badge, int tint, boolean selected, UiCanvas.Scene emblem)
        implements UiDocument.Control {
    public UiCard {
        Objects.requireNonNull(subtitle);
        Objects.requireNonNull(badge);
        Objects.requireNonNull(emblem);
        if (subtitle.length() > 96 || badge.length() > 48 || (tint >>> 24) != 255)
            throw new IllegalArgumentException("Illustrated card limits");
    }
}
