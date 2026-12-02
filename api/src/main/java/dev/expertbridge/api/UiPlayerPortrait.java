package dev.expertbridge.api;

import java.util.*;

/** Read-only profile portrait. Empty textures resolve through the native UUID/profile cache.
 * A missing skin is reported as unavailable and is never silently presented as this player's skin. */
public record UiPlayerPortrait(UUID player, String name, String textures, String signature)
        implements UiDocument.Control {
    public UiPlayerPortrait(UUID player, String name) {
        this(player, name, "", "");
    }

    public UiPlayerPortrait {
        Objects.requireNonNull(player);
        Objects.requireNonNull(name);
        Objects.requireNonNull(textures);
        Objects.requireNonNull(signature);
        if (!name.matches("[a-zA-Z0-9_]{1,16}")
                || textures.length() > 16384
                || signature.length() > 2048
                || !textures.matches("[A-Za-z0-9+/=]*")
                || !signature.matches("[A-Za-z0-9+/=]*")
                || textures.isEmpty() && !signature.isEmpty())
            throw new IllegalArgumentException("Profile portrait limits");
    }
}
