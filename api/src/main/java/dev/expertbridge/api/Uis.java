package dev.expertbridge.api;

import java.util.*;
import java.util.function.Consumer;

/** Server-thread UI service. Each registration owns one namespace; close it on plugin disable. */
public interface Uis {
    boolean supported(UUID player);

    Optional<UiCapabilities> capabilities(UUID player);

    Owner register(String namespace);

    interface Owner extends AutoCloseable {
        Optional<UiDocument> document(UUID player, UUID session);

        UUID open(UUID player, UiDocument document);

        boolean current(UUID player, UUID session, long revision);

        boolean hud(UUID player, UiDocument document);

        boolean inventory(UUID player, UiDocument document);

        void removeInventory(UUID player, ActionId template);

        void removeHud(UUID player, ActionId template);

        boolean update(UUID player, UUID session, UiDocument document);

        /** Refresh read-only values without expiring already displayed, unchanged controls.
         * Changes to interactive nodes/ancestors still establish a strict action barrier.
         * Gameplay handlers must always validate their own domain revision and permissions.
         * Older providers fall back to the ordinary strict update. */
        default boolean updateLive(UUID player, UUID session, UiDocument document) {
            return update(player, session, document);
        }

        void close(UUID player, UUID session);

        Subscription onAction(Consumer<Action> listener);

        Subscription onClose(Consumer<Closed> listener);

        Subscription onReady(Consumer<Ready> listener);

        @Override
        void close();
    }

    enum Outcome {
        DISPATCHED,
        HANDLER_ERROR,
        INVALID,
        STALE,
        RATE_LIMIT,
        NOT_READY
    }

    /** Read-only page request; generation must change when a provider/query changes. */
    record PageRequest(long generation, int start) {
        public PageRequest {
            if (generation < 0 || start < 0)
                throw new IllegalArgumentException("Invalid list range");
        }

        public String value() {
            return generation + ":" + start;
        }

        public static PageRequest parse(String value) {
            if (value == null || !value.matches("[0-9]{1,19}:[0-9]{1,7}"))
                throw new IllegalArgumentException("Invalid list range payload");
            int split = value.indexOf(':');
            return new PageRequest(
                    Long.parseLong(value.substring(0, split)),
                    Integer.parseInt(value.substring(split + 1)));
        }
    }

    record Ready(UUID player, UUID session, long revision, ActionId template) {}

    enum CloseReason {
        CLIENT,
        SERVER,
        DISCONNECT,
        OWNER_DISABLED,
        CONSENT_REVOKED,
        BACKEND_SWITCH,
        LOCAL_RESET,
        SCREEN_CHANGED
    }

    record Closed(UUID player, UUID session, CloseReason reason, ActionId template) {}

    record Action(
            UUID player,
            UUID session,
            String key,
            ActionId action,
            String value,
            long sequence,
            long revision,
            ActionId template) {}
}
