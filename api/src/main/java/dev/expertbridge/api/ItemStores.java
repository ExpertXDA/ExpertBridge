package dev.expertbridge.api;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

/** Server-owned item storage. Item bytes are supplied by a platform codec, never by UI input. */
public interface ItemStores {
    /** Cell group used in transaction events for the player's native storage slots 0–35. */
    ActionId PLAYER_INVENTORY = new ActionId("expertbridge:player_inventory");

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

        public int byteSize() {
            return bytes.length;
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

    enum SlotAccess {
        INPUT_OUTPUT,
        READ_ONLY,
        /** Players can take stored items, and only the owner can put items into this slot. */
        OUTPUT_ONLY
    }

    record Slot(String key, String hint, int limit, SlotAccess access, Predicate<Item> accepts) {
        public Slot(String key, String hint, int limit, boolean readOnly, Predicate<Item> accepts) {
            this(key, hint, limit, readOnly ? SlotAccess.READ_ONLY : SlotAccess.INPUT_OUTPUT, accepts);
        }

        public Slot {
            Objects.requireNonNull(key);
            Objects.requireNonNull(hint);
            Objects.requireNonNull(access);
            Objects.requireNonNull(accepts);
            if (!key.matches("[a-zA-Z0-9_.-]{1,80}")
                    || key.startsWith("__bridge_")
                    || hint.length() > 512
                    || limit < 1
                    || limit > 99) throw new IllegalArgumentException("Invalid slot definition");
        }

        public boolean readOnly() { return access == SlotAccess.READ_ONLY; }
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

    /** One consistent snapshot of the requested shared cells. A refusal contains no cells. */
    record SharedRead(Result result, Map<Cell, Optional<Item>> items) {
        public SharedRead {
            Objects.requireNonNull(result);
            items = Map.copyOf(items);
        }
    }

    /** Personal cells read from the same playerdata snapshot. */
    record PersonalRead(Result result, Map<Cell, Optional<Item>> items) {
        public PersonalRead {
            Objects.requireNonNull(result);
            items = Map.copyOf(items);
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

    /** Number of stacks waiting for the player after a managed cursor was settled into recovery. */
    default int recoveryStacks(UUID player) {
        return 0;
    }

    /** Return the first recoverable stack to a compatible native inventory slot. */
    default Result claimRecovery(UUID player) {
        return Result.UNSUPPORTED;
    }

    interface Owner extends AutoCloseable {
        void define(Group definition);

        /** Define backend-local persistent cells seen by all players granted this group. */
        default void defineShared(Group definition) {
            throw new UnsupportedOperationException("Shared item stores are unavailable");
        }

        /** Read up to 256 granted cells in one snapshot. Invoke on the server thread and wait asynchronously. */
        default CompletableFuture<SharedRead> readShared(UUID player, List<Cell> cells) {
            return CompletableFuture.completedFuture(new SharedRead(Result.UNSUPPORTED, Map.of()));
        }

        /** Move between two shared cells with normal slot limits and player restrictions. */
        default CompletableFuture<Result> transferShared(UUID player, Cell from, Cell to, int amount) {
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        }

        /** Move up to amount from native storage slot 0–35 into a shared cell. */
        default CompletableFuture<Result> depositShared(UUID player, int inventorySlot, Cell to, int amount) {
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        }

        /** Move up to amount from a shared cell into native storage slot 0–35. */
        default CompletableFuture<Result> withdrawShared(UUID player, Cell from, int inventorySlot, int amount) {
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        }

        /** Apply a left or right click between a shared cell and the player's native cursor. */
        default CompletableFuture<Result> clickShared(UUID player, Cell cell, boolean right) {
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        }

        /**
         * Apply a trusted server recipe or other owner-controlled update to shared cells.
         * Every expected item is compared before any cell is written. Output-only and read-only
         * cells can be produced into by their owner. After items must come from the server, never a UI request.
         * Completion APPLIED means the journal was committed. Do not wait on the server thread.
         */
        default CompletableFuture<Result> updateShared(UUID player, List<Change> changes) {
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        }

        Result availability(UUID player, ActionId group, boolean available);

        Read read(UUID player, Cell cell);

        /** Read up to 256 granted personal cells in one playerdata snapshot. */
        default PersonalRead readPersonal(UUID player, List<Cell> cells) {
            return new PersonalRead(Result.UNSUPPORTED, Map.of());
        }

        /**
         * Apply a trusted recipe or migration to personal cells in one playerdata update.
         * Compares every expected item, including read-only and output-only cells. Replacements
         * must come from the server. Native inventory and the cursor are outside this operation.
         */
        default Result updatePersonal(UUID player, List<Change> changes) {
            return Result.UNSUPPORTED;
        }

        Result transfer(UUID player, Cell from, Cell to, int amount);

        /** Move up to amount from a native storage or hotbar slot into this owner's cell. */
        default Result deposit(UUID player, int inventorySlot, Cell to, int amount) {
            return Result.UNSUPPORTED;
        }

        /** Move up to amount to a native storage or hotbar slot from this owner's cell. */
        default Result withdraw(UUID player, Cell from, int inventorySlot, int amount) {
            return Result.UNSUPPORTED;
        }

        /** Apply a left or right click between a personal cell and the player's native cursor. */
        default Result click(UUID player, Cell cell, boolean right) {
            return Result.UNSUPPORTED;
        }

        Subscription before(Consumer<Before> listener);

        Subscription after(Consumer<Transaction> listener);

        @Override
        void close();
    }
}
