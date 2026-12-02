package dev.expertbridge.core;

/** The prior local capture may survive only an identical, still-valid renewal. */
public final class SceneButtonContinuity {
    private SceneButtonContinuity() {}

    public static boolean preserves(boolean applied, boolean valid, ActorCollisionWire.Set oldGrant,
                                    int oldButtons, ActorCollisionWire.Set next, int nextButtons) {
        return applied && valid && oldGrant != null && next != null
                && oldGrant.epoch() == next.epoch()
                && next.sequence() > oldGrant.sequence()
                && oldGrant.token().equals(next.token())
                && oldGrant.scene().equals(next.scene())
                && oldGrant.rule().equals(next.rule())
                && oldButtons == nextButtons;
    }
}
