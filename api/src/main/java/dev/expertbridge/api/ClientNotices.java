package dev.expertbridge.api;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Server-thread, presentation-only plain chat notices. No commands, links or action dispatch.
 * Key placeholders such as {open} resolve to the client's current localized binding.
 * Close the exclusive namespace registration when the consumer is disabled. */
public interface ClientNotices {
    int VERSION = 1, MAX_TEXT = 2048, MAX_BINDINGS = 8;

    record Notice(String text, Map<String, ActionId> keyBindings) {
        public Notice(String text) { this(text, Map.of()); }
        public Notice {
            Objects.requireNonNull(text);
            if (text.isEmpty() || text.length() > MAX_TEXT)
                throw new IllegalArgumentException("Notice text bound");
            keyBindings = Map.copyOf(keyBindings);
            if (keyBindings.size() > MAX_BINDINGS)
                throw new IllegalArgumentException("Notice key label bound");
            keyBindings.forEach((key, action) -> {
                if (!key.matches("[a-zA-Z0-9_.-]{1,32}"))
                    throw new IllegalArgumentException("Notice placeholder");
                Objects.requireNonNull(action);
            });
        }
    }

    boolean supported(UUID player);
    Owner register(String namespace);

    interface Owner extends AutoCloseable {
        /** Sends normal chat, never an action bar. False means unsupported or rate limited.
         * Each binding must belong to this owner's namespace. True means emitted, not acknowledged. */
        boolean chat(UUID player, Notice notice);
        @Override void close();
    }
}
