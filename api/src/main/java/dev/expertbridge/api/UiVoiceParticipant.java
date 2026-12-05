package dev.expertbridge.api;

import java.util.Objects;
import java.util.UUID;

/** Local speech activity and playback volume for one participant in an authorized audio channel. */
public record UiVoiceParticipant(UUID channel, UUID player) implements UiDocument.Control {
    public UiVoiceParticipant {
        Objects.requireNonNull(channel);
        Objects.requireNonNull(player);
    }
}
