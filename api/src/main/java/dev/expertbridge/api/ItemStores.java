package dev.expertbridge.api;

import java.util.*;
import java.util.function.*;

/** Server-owned item storage. Item bytes are supplied by a platform codec, never by UI input. */
public interface ItemStores {
    enum DeathPolicy {
        KEEP,
        DROP,
        FOLLOW_VANILLA
    }

    enum ClosePolicy {
        RETURN_TO_PLAYER,
        RECOVERY
    }

    enum Result {
        APPLIED,
        NO_PLAYER,
        DENIED,
        INVALID_SLOT,
        FILTERED,
        FULL,
        BUSY,
        STATE_CHANGED,
        RECOVERY_REQUIRED,
        UNSUPPORTED,
        LIMIT
    }

    enum Phase {
        SETTLED,
        IN_USE,
        RECOVERY_REQUIRED,
        UNKNOWN_FORMAT
    }

    record Item(ActionId format, byte[] bytes) {
        public Item {
            Objects.requireNonNull(format);
            Objects.requireNonNull(bytes);
            if (bytes.length == 0 || bytes.length > 1024 * 1024)
                throw new IllegalArgumentException("Item byte limit");
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Item i
                    && format.equals(i.format)
                    && Arrays.equals(bytes, i.bytes);
        }

        @Override
        public int hashCode() {
            return 31 * format.hashCode() + Arrays.hashCode(bytes);
        }
    }

    record Slot(String key, String hint, int limit, boolean readOnly, Predicate<Item> accepts) {
        public Slot {
            Objects.requireNonNull(key);
            Objects.requireNonNull(hint);
            Objects.requireNonNull(accepts);
            if (!key.matches("[a-zA-Z0-9_.-]{1,80}")
                    || key.startsWith("__bridge_")
                    || hint.length() > 512
                    || limit < 1
                    || limit > 99) throw new IllegalArgumentException("Invalid slot definition");
        }
    }

    record Group(
            ActionId id, String title, List<Slot> slots, DeathPolicy death, ClosePolicy close) {
        public Group {
            Objects.requireNonNull(id);
            Objects.requireNonNull(title);
            Objects.requireNonNull(death);
            Objects.requireNonNull(close);
            slots = List.copyOf(slots);
            if (title.length() > 160
                    || slots.isEmpty()
                    || slots.size() > 256
                    || slots.stream().map(Slot::key).distinct().count() != slots.size())
                throw new IllegalArgumentException("Invalid storage group");
        }
    }

    record Cell(ActionId group, String slot) {
        public Cell {
            Objects.requireNonNull(group);
            Objects.requireNonNull(slot);
        }
    }

    record Read(Result result, Optional<Item> item) {
        public Read {
            Objects.requireNonNull(result);
            Objects.requireNonNull(item);
        }
    }

    record Change(Cell cell, Optional<Item> before, Optional<Item> after) {
        public Change {
            Objects.requireNonNull(cell);
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
        }
    }

    record Transaction(
            UUID operation,
            UUID player,
            List<Change> changes,
            Optional<Item> cursorBefore,
            Optional<Item> cursorAfter) {
        public Transaction {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(player);
            changes = List.copyOf(changes);
            Objects.requireNonNull(cursorBefore);
            Objects.requireNonNull(cursorAfter);
        }
    }

    final class Before {
        private final Transaction transaction;
        private boolean cancelled;

        public Before(Transaction transaction) {
            this.transaction = Objects.requireNonNull(transaction);
        }

        public Transaction transaction() {
            return transaction;
        }

        public boolean cancelled() {
            return cancelled;
        }

        public void cancel() {
            cancelled = true;
        }
    }

    Owner register(String namespace);

    Phase phase(UUID player);

    interface Owner extends AutoCloseable {
        void define(Group definition);

        Result availability(UUID player, ActionId group, boolean available);

        Read read(UUID player, Cell cell);

        Result transfer(UUID player, Cell from, Cell to, int amount);

        Subscription before(Consumer<Before> listener);

        Subscription after(Consumer<Transaction> listener);

        @Override
        void close();
    }
}
