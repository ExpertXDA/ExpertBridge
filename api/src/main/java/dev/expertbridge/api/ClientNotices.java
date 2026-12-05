package dev.expertbridge.api;

import java.util.Map;
import java.util.List;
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

    enum ChatOperation { SYSTEM, SIGNED_DECORATION, REMOVE, CLEAR_OWNER, STYLED_SYSTEM }

    int MAX_STYLED_COMPACT = 600, MAX_STYLED_EXPANDED = 1800;

    /** A delivery key belongs to one owner. Only a system delivery has its own displayed text. */
    record ChatEntry(ChatOperation operation, String deliveryId, String signature, String compact, String expanded) {
        public ChatEntry {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(signature);
            Objects.requireNonNull(compact);
            Objects.requireNonNull(expanded);
            if (operation != ChatOperation.CLEAR_OWNER) UiDocument.requireOpaqueKey(deliveryId);
            else if (!"".equals(deliveryId)) throw new IllegalArgumentException("Owner clear has no delivery key");
            boolean styled = operation == ChatOperation.STYLED_SYSTEM;
            if (compact.length() > (styled ? MAX_STYLED_COMPACT : 160)
                    || expanded.length() > (styled ? MAX_STYLED_EXPANDED : 400))
                throw new IllegalArgumentException("Chat presentation text exceeds its budget");
            if (operation == ChatOperation.SIGNED_DECORATION) {
                if (!signature.matches("[0-9a-f]{512}") || compact.isBlank() && expanded.isBlank())
                    throw new IllegalArgumentException("Expected the exact vanilla signature and a decoration");
            } else if (!signature.isEmpty()) throw new IllegalArgumentException("Unexpected chat signature");
            if ((operation == ChatOperation.SYSTEM || styled) && compact.isBlank())
                throw new IllegalArgumentException("Expected a compact system message");
            if ((operation == ChatOperation.REMOVE || operation == ChatOperation.CLEAR_OWNER)
                    && (!compact.isEmpty() || !expanded.isEmpty())) throw new IllegalArgumentException("Unexpected removal contents");
        }
    }

    enum Signal { INFO, SUCCESS, WARNING }

    record ToastAction(ActionId action, String label) {
        public ToastAction {
            Objects.requireNonNull(action);
            Objects.requireNonNull(label);
            if (label.isBlank() || label.length() > 45) throw new IllegalArgumentException("Invalid toast action label");
        }
    }

    record Toast(String id, String title, String body, Signal signal, int ttlMillis, List<ToastAction> actions) {
        public Toast {
            UiDocument.requireOpaqueKey(id);
            Objects.requireNonNull(title);
            Objects.requireNonNull(body);
            Objects.requireNonNull(signal);
            actions = List.copyOf(actions);
            if (title.isBlank() || title.length() > 80 || body.length() > 180 || ttlMillis < 1000 || ttlMillis > 30000
                    || actions.size() > 2 || actions.stream().map(ToastAction::action).distinct().count() != actions.size())
                throw new IllegalArgumentException("Invalid toast bounds");
        }
    }

    record ToastRequest(UUID player, String id, ActionId action) {}

    boolean supported(UUID player);
    default boolean supportsChatEntries(UUID player) { return false; }
    /** Styled text accepts section-sign formatting and hex colors. Escape a literal section sign as §§. */
    default boolean supportsStyledChatEntries(UUID player) { return false; }
    Owner register(String namespace);

    interface Owner extends AutoCloseable {
        /** Sends normal chat, never an action bar. False means unsupported or rate limited.
         * Each binding must belong to this owner's namespace. True means emitted, not acknowledged. */
        boolean chat(UUID player, Notice notice);
        /** The caller uses the ordinary system fallback only when a SYSTEM entry returns false. */
        default boolean entry(UUID player, ChatEntry entry) { return false; }
        default boolean toast(UUID player, Toast toast) { return false; }
        default boolean dismissToast(UUID player, String id) { return false; }
        default Subscription onToastAction(java.util.function.Consumer<ToastRequest> listener) {
            throw new UnsupportedOperationException("Interactive notices unavailable");
        }
        @Override void close();
    }
}
