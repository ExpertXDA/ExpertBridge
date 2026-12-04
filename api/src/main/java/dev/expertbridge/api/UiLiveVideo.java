package dev.expertbridge.api;

import java.util.Objects;
import java.util.UUID;

/** Displays an already authorized live video channel. A null source selects the first visible publisher. */
public record UiLiveVideo(UUID channel, UUID source, boolean overlayOnClose) implements UiDocument.Control {
    public UiLiveVideo {
        Objects.requireNonNull(channel, "channel");
    }

    public UiLiveVideo(UUID channel, UUID source) {
        this(channel, source, false);
    }

    public UiLiveVideo(UUID channel) {
        this(channel, null);
    }
}
