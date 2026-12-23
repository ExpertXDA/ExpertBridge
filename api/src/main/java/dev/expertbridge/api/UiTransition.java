package dev.expertbridge.api;

import java.util.Objects;

/** Local fade at window open and close. Hit boxes apply immediately on open. Closing disables input immediately. */
public record UiTransition(Effect effect, int millis) {
    public enum Effect { FADE }
    public UiTransition {
        Objects.requireNonNull(effect);
        if (millis < 1 || millis > 400) throw new IllegalArgumentException("Transition duration");
    }
}
