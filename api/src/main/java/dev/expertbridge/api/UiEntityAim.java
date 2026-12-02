package dev.expertbridge.api;

import java.util.Objects;

/** Read-only, window-local arm direction towards a semantic UI anchor. Requires UI24.
 * Equipment is the subject's extracted equipment, never an item grant or gameplay animation. */
public record UiEntityAim(UiEntityPreview actor, String target, Arm arm, int transitionMillis)
        implements UiDocument.Control {
    public enum Arm {
        MAIN_HAND,
        OFF_HAND
    }

    public UiEntityAim {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(target);
        Objects.requireNonNull(arm);
        if (!target.isEmpty() && !target.matches("[a-zA-Z0-9_.-]{1,96}")
                || transitionMillis < 0
                || transitionMillis > 500) throw new IllegalArgumentException("Entity aim limits");
        if (!actor.props().isEmpty())
            throw new IllegalArgumentException("Aimed actor cannot mix legacy props");
    }
}
