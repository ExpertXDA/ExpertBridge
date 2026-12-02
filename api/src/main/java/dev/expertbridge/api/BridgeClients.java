package dev.expertbridge.api;

import dev.expertbridge.api.ExpertBridgeApi.SessionEvent;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Reads negotiated client state and observes connection changes on the server thread. */
public interface BridgeClients {
    ClientState state(UUID player);

    Set<EventType> capabilities(UUID player);

    boolean fallbackRequired(UUID player);

    /** Version reported in the handshake, without authenticated attestation. */
    default Optional<String> clientVersion(UUID player) {
        return Optional.empty();
    }

    Subscription onSession(Consumer<SessionEvent> listener);

    default Subscription onDisconnect(Consumer<SessionEvent> listener) {
        return onSession(
                event -> {
                    if (!event.connected()) listener.accept(event);
                });
    }
}
