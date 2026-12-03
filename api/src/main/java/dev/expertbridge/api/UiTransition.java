package dev.expertbridge.api;

import java.util.Objects;

/** Local presentation transition. Focus and click bounds apply immediately. */
public record UiTransition(Effect effect, int millis) {
    public enum Effect { FADE }
    public UiTransition {
        Objects.requireNonNull(effect);
        if (millis < 1 || millis > 400) throw new IllegalArgumentException("Transition duration");
    }
}
