package dev.expertbridge.api;

import java.util.Objects;

/** A window-local chord that activates an existing button by node key. */
public record UiShortcut(String button, char key, Modifier modifier, boolean shift) {
    public static final int SCHEMA = 42;
    public static final int MAX_PER_WINDOW = 16;

    public enum Modifier { CONTROL, ALT }

    public UiShortcut(String button, char key, Modifier modifier) {
        this(button, key, modifier, false);
    }

    public UiShortcut {
        UiDocument.requireOpaqueKey(button);
        Objects.requireNonNull(modifier);
        if (key >= 'a' && key <= 'z') key = Character.toUpperCase(key);
        if (!(key >= 'A' && key <= 'Z') && !(key >= '0' && key <= '9'))
            throw new IllegalArgumentException("UI shortcut requires a letter A–Z or digit 0–9");
    }
}
