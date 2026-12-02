package dev.expertbridge.api;

import java.util.*;

/** Built-in bounded action feedback. References only semantic UI keys; never executable effects. */
public final class UiEffects {
    private UiEffects() {}

    public enum Outcome {
        ACCEPTED,
        REJECTED
    }

    public record Reply(long sequence, Outcome outcome, String target, String message) {
        public Reply {
            Objects.requireNonNull(outcome);
            Objects.requireNonNull(message);
            if (sequence < 0 || !key(target) || message.length() > 160)
                throw new IllegalArgumentException("Invalid visual action reply");
        }
    }

    public record Button(
            boolean selected, String target, String fallback, String symbol, Optional<Reply> reply)
            implements UiDocument.Control {
        public Button(boolean selected, String target, String fallback, Optional<Reply> reply) {
            this(selected, target, fallback, "", reply);
        }

        public Button {
            Objects.requireNonNull(reply);
            Objects.requireNonNull(symbol);
            if (!key(target)
                    || !key(fallback)
                    || target.isEmpty() && fallback.isEmpty()
                    || symbol.length() > 96)
                throw new IllegalArgumentException("Invalid visual action anchors");
        }
    }

    public record Receipt(String source, Reply reply) {
        public Receipt {
            Objects.requireNonNull(reply);
            if (!key(source) || source.isEmpty())
                throw new IllegalArgumentException("Invalid visual receipt source");
        }
    }

    /** A reply may refer to the source button removed by that very operation. */
    public record Replies(List<Receipt> receipts) implements UiDocument.Control {
        public Replies {
            receipts = List.copyOf(receipts);
            if (receipts.size() > 16
                    || receipts.stream()
                                    .map(r -> r.source() + ":" + r.reply().sequence())
                                    .distinct()
                                    .count()
                            != receipts.size())
                throw new IllegalArgumentException("Visual receipt budget/duplicates");
        }
    }

    private static boolean key(String key) {
        return key != null && (key.isEmpty() || key.matches("[a-zA-Z0-9_.-]{1,96}"));
    }
}
