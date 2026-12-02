package dev.expertbridge.api;

import java.util.*;

/** Read-only native GUI scene. Entity UUIDs resolve only in the viewer's loaded client world.
 * Empty entity selects the local player. No entity creation, URLs or gameplay animation packets.
 * revision is a semantic reaction cue, not a stream of animation frames. */
public record UiEntityPreview(
        Optional<UUID> entity,
        State state,
        long revision,
        List<String> lookTargets,
        int tint,
        int framesPerSecond,
        boolean equipment,
        Set<Prop> props)
        implements UiDocument.Control {
    public enum State {
        IDLE,
        LOOK_AT,
        TURN,
        POINT,
        CAST_PREVIEW,
        INSPECT,
        ACCEPT,
        REJECT,
        RITUAL,
        RETURN_IDLE
    }

    public enum Prop {
        FLOATING_BOOK,
        CORE
    }

    public UiEntityPreview {
        Objects.requireNonNull(entity);
        Objects.requireNonNull(state);
        lookTargets = List.copyOf(lookTargets);
        props = Set.copyOf(props);
        if (revision < 0
                || lookTargets.size() > 32
                || new HashSet<>(lookTargets).size() != lookTargets.size()
                || lookTargets.stream().anyMatch(key -> !key.matches("[a-zA-Z0-9_.-]{1,96}"))
                || (tint >>> 24) != 255
                || framesPerSecond < 10
                || framesPerSecond > 60)
            throw new IllegalArgumentException("Entity preview limits");
    }

    public static UiEntityPreview self(List<String> targets, int tint) {
        return new UiEntityPreview(
                Optional.empty(), State.IDLE, 0, targets, tint, 30, true, Set.of());
    }
}
