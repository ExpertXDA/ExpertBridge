package dev.expertbridge.api;

import java.util.Objects;

/** A consumer-authored model displayed before a detached native actor, inside one clipped scene. */
public record UiActorScene(UiEntityPreview actor, UiMesh.Scene model, Pose pose)
        implements UiDocument.Control {
    public enum Pose {
        NATURAL,
        HANDS_FORWARD
    }

    public UiActorScene {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(model);
        Objects.requireNonNull(pose);
        if (!actor.props().isEmpty())
            throw new IllegalArgumentException("Authored scene cannot mix legacy props");
    }
}
