package dev.expertbridge.api;

import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;

/** Server-thread UI service. Each registration owns one namespace; close it on plugin disable. */
public interface Uis {
    boolean supported(UUID player);

    Optional<UiCapabilities> capabilities(UUID player);

    Owner register(String namespace);

    interface Owner extends AutoCloseable {
        Optional<UiDocument> document(UUID player, UUID session);

        UUID open(UUID player, UiDocument document);
        /** Grants a toolbar until explicitly closed or the connection is replaced. */
        default UUID chatComposer(UUID player, UiDocument document) {
            throw new UnsupportedOperationException("Chat composer requires UI schema 33");
        }

        boolean current(UUID player, UUID session, long revision);

        boolean hud(UUID player, UiDocument document);

        boolean inventory(UUID player, UiDocument document);

        void removeInventory(UUID player, ActionId template);

        void removeHud(UUID player, ActionId template);

        boolean update(UUID player, UUID session, UiDocument document);

        /** Escape calls the server-thread parent provider so access can be checked again before returning. */
        default boolean navigate(UUID player, UUID session, long revision, UiDocument child,
                                 java.util.function.Supplier<Optional<UiDocument>> parent) { return false; }

        /** Refresh read-only values without expiring already displayed, unchanged controls.
         * Changes to interactive nodes/ancestors still establish a strict action barrier.
         * Gameplay handlers must always validate their own domain revision and permissions.
         * Older providers fall back to the ordinary strict update. */
        default boolean updateLive(UUID player, UUID session, UiDocument document) {
            return update(player, session, document);
        }
        /** Refresh button captions or tooltips when their values do not change an action's meaning.
         * Only the named buttons may change those two fields without expiring an outstanding action.
         * Standard buttons and buttons with a selected state support this refresh.
         * Older providers apply the regular live-update rules. */
        default boolean updateLive(UUID player, UUID session, UiDocument document, Set<String> liveLabelKeys) {
            return updateLive(player, session, document);
        }
        /** Replaces one existing row without changing its key or the list generation. */
        default boolean replaceMeasuredRow(UUID player, UUID session, long revision, String listKey, MeasuredList.Row row) {
            if (!current(player, session, revision)) return false;
            var displayed = document(player, session).orElse(null);
            if (displayed == null) return false;
            var node = displayed.index().get(listKey);
            if (node == null || !(node.control() instanceof MeasuredList list)) return false;
            var rows = new ArrayList<>(list.rows());
            for (int i = 0; i < rows.size(); i++) {
                var previous = rows.get(i);
                if (!previous.key().equals(row.key())) continue;
                if (previous.version() >= row.version()) return false;
                rows.set(i, row);
                var updated = new MeasuredList(list.generation(), list.before(), list.after(), list.pageLimit(),
                        list.estimatedHeight(), list.initiallyFollowTail(), rows, list.textLayout());
                return updateLive(player, session, displayed.replaceControl(listKey, updated));
            }
            return false;
        }

        void close(UUID player, UUID session);

        Subscription onAction(Consumer<Action> listener);
        /** One submit handler per owner. Validate the domain scope and references before accepting. */
        default Subscription onDraftSubmit(Function<DraftSubmit, DraftReply> listener) {
            throw new UnsupportedOperationException("Local drafts require UI schema 33");
        }
        /** Completion is consumed on the server thread and discarded if the editor is no longer current. */
        default Subscription onDraftSubmitAsync(Function<DraftSubmit, CompletionStage<DraftReply>> listener) {
            throw new UnsupportedOperationException("Local drafts require UI schema 33");
        }
        default Subscription onDraftActivity(Consumer<DraftActivity> listener) {
            throw new UnsupportedOperationException("Local drafts require UI schema 33");
        }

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

    record DraftSubmit(UUID player, UUID session, long revision, long requestId, ActionId action,
                       String scope, String text, String replyTo, List<String> stagedAttachments) {
        public DraftSubmit { stagedAttachments = List.copyOf(stagedAttachments); }
    }

    enum DraftActivityState { START, STOP }

    record DraftActivity(UUID player, UUID session, String scope, DraftActivityState state) {}

    /** A rejection contains a bounded client-facing message. */
    record DraftReply(boolean accepted, String messageId, String reason) {
        public DraftReply {
            Objects.requireNonNull(messageId);
            Objects.requireNonNull(reason);
            if (accepted) UiDocument.requireOpaqueKey(messageId);
            if (accepted && !reason.isEmpty() || !accepted && (!messageId.isEmpty() || reason.isBlank()
                    || reason.length() > 192 || reason.codePoints().anyMatch(Character::isISOControl)))
                throw new IllegalArgumentException("Invalid draft reply");
        }

        public static DraftReply accepted(String messageId) { return new DraftReply(true, messageId, ""); }
        public static DraftReply rejected(String reason) { return new DraftReply(false, "", reason); }
    }
}
