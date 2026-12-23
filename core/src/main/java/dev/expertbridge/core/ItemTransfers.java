package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.ItemStores.SlotAccess;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** Pure item planning. Applying the result, participant reservations and durable commit are separate. */
public final class ItemTransfers {
    public interface Codec {
        int count(ItemStores.Item item);

        int maximum(ItemStores.Item item);

        boolean similar(ItemStores.Item a, ItemStores.Item b);

        /** Preserve every component; only the quantity may change. Zero is represented by Optional.empty(). */
        ItemStores.Item withCount(ItemStores.Item item, int count);
    }

    public record Slot(
            ItemStores.Cell cell,
            Optional<ItemStores.Item> item,
            int limit,
            SlotAccess access,
            Predicate<ItemStores.Item> accepts) {
        public Slot(ItemStores.Cell cell, Optional<ItemStores.Item> item, int limit, boolean readOnly,
                    Predicate<ItemStores.Item> accepts) {
            this(cell, item, limit, readOnly ? SlotAccess.READ_ONLY : SlotAccess.INPUT_OUTPUT, accepts);
        }

        public Slot {
            Objects.requireNonNull(cell);
            Objects.requireNonNull(item);
            Objects.requireNonNull(access);
            Objects.requireNonNull(accepts);
            if (limit < 1 || limit > 99)
                throw new IllegalArgumentException("Slot limit outside 1..99");
        }
    }

    public record Plan(
            ItemStores.Result result,
            List<ItemStores.Change> changes,
            Optional<ItemStores.Item> cursorBefore,
            Optional<ItemStores.Item> cursorAfter) {
        public Plan {
            Objects.requireNonNull(result);
            changes = List.copyOf(changes);
            Objects.requireNonNull(cursorBefore);
            Objects.requireNonNull(cursorAfter);
        }

        public boolean changed() {
            return !changes.isEmpty() || !cursorBefore.equals(cursorAfter);
        }
    }

    private final Codec codec;

    public ItemTransfers(Codec codec) {
        this.codec = Objects.requireNonNull(codec);
    }

    private int count(Optional<ItemStores.Item> item) {
        return item.map(
                        i -> {
                            int amount = codec.count(i), max = codec.maximum(i);
                            if (amount < 1 || max < 1 || max > 99 || amount > max)
                                throw new IllegalArgumentException(
                                        "Invalid authoritative item quantity");
                            return amount;
                        })
                .orElse(0);
    }

    private Optional<ItemStores.Item> amount(ItemStores.Item item, int amount) {
        if (amount == 0) return Optional.empty();
        var next = codec.withCount(item, amount);
        if (codec.count(next) != amount
                || !codec.similar(item, next)
                || !item.format().equals(next.format()))
            throw new IllegalArgumentException("Item codec changed components or quantity");
        return Optional.of(next);
    }

    private int capacity(Slot slot, ItemStores.Item item) {
        return Math.min(slot.limit(), codec.maximum(item));
    }

    private boolean accepts(Slot slot, Optional<ItemStores.Item> item) {
        return item.isEmpty()
                || codec.count(item.get()) <= capacity(slot, item.get())
                        && slot.accepts().test(item.get());
    }

    private Plan refuse(ItemStores.Result result, Optional<ItemStores.Item> cursor) {
        return new Plan(result, List.of(), cursor, cursor);
    }

    /** Compare and replace owner-controlled cells without applying any part of the plan. */
    public Plan replace(List<ItemStores.Change> requested, Function<ItemStores.Cell, Slot> source) {
        var emptyCursor = Optional.<ItemStores.Item>empty();
        var changes = new ArrayList<ItemStores.Change>(requested.size());
        for (var change : requested) {
            var slot = source.apply(change.cell());
            if (!slot.item().equals(change.before())) return refuse(ItemStores.Result.STATE_CHANGED, emptyCursor);
            if (change.after().isPresent()) {
                var item = change.after().orElseThrow();
                if (count(change.after()) > slot.limit()) return refuse(ItemStores.Result.FULL, emptyCursor);
                if (!slot.accepts().test(item)) return refuse(ItemStores.Result.FILTERED, emptyCursor);
            }
            if (!change.before().equals(change.after())) changes.add(change);
        }
        return new Plan(ItemStores.Result.APPLIED, changes, emptyCursor, emptyCursor);
    }

    /** Vanilla left/right semantics, including right-click swap for incompatible stacks. */
    public Plan click(Slot slot, Optional<ItemStores.Item> cursor, boolean right) {
        int stored = count(slot.item()), carried = count(cursor);
        if (slot.access() == SlotAccess.READ_ONLY) return refuse(ItemStores.Result.DENIED, cursor);
        if (slot.access() == SlotAccess.OUTPUT_ONLY) return takeOutput(slot, cursor, stored, carried, right);
        var after = slot.item();
        var nextCursor = cursor;
        if (carried == 0) {
            if (stored == 0) return refuse(ItemStores.Result.APPLIED, cursor);
            int moved = right ? (stored + 1) / 2 : stored;
            nextCursor = amount(slot.item().get(), moved);
            after = amount(slot.item().get(), stored - moved);
        } else if (stored == 0) {
            int moved = Math.min(right ? 1 : carried, capacity(slot, cursor.get()));
            after = amount(cursor.get(), moved);
            nextCursor = amount(cursor.get(), carried - moved);
            if (!accepts(slot, after)) return refuse(ItemStores.Result.FILTERED, cursor);
        } else if (codec.similar(slot.item().get(), cursor.get())) {
            int moved =
                    Math.min(
                            Math.max(0, capacity(slot, cursor.get()) - stored),
                            right ? 1 : carried);
            if (moved == 0) return refuse(ItemStores.Result.FULL, cursor);
            after = amount(slot.item().get(), stored + moved);
            nextCursor = amount(cursor.get(), carried - moved);
            if (!accepts(slot, after)) return refuse(ItemStores.Result.FILTERED, cursor);
        } else {
            after = cursor;
            nextCursor = slot.item();
            if (!accepts(slot, after)) return refuse(ItemStores.Result.FILTERED, cursor);
        }
        if (count(after) + count(nextCursor) != stored + carried)
            throw new IllegalStateException("Item plan violates quantity conservation");
        return new Plan(
                ItemStores.Result.APPLIED,
                List.of(new ItemStores.Change(slot.cell(), slot.item(), after)),
                cursor,
                nextCursor);
    }

    private Plan takeOutput(Slot slot, Optional<ItemStores.Item> cursor, int stored, int carried, boolean right) {
        if (stored == 0) return refuse(cursor.isEmpty() ? ItemStores.Result.APPLIED : ItemStores.Result.DENIED, cursor);
        var product = slot.item().orElseThrow();
        if (cursor.isPresent() && !codec.similar(product, cursor.orElseThrow()))
            return refuse(ItemStores.Result.DENIED, cursor);
        int requested = right ? (carried == 0 ? (stored + 1) / 2 : 1) : stored;
        int moved = Math.min(requested, codec.maximum(product) - carried);
        if (moved <= 0) return refuse(ItemStores.Result.FULL, cursor);
        return new Plan(ItemStores.Result.APPLIED,
                List.of(new ItemStores.Change(slot.cell(), slot.item(), amount(product, stored - moved))),
                cursor, amount(cursor.orElse(product), carried + moved));
    }

    /** Directed transfer with the rejection reason for one specific destination. */
    public Plan move(Slot source, Slot target, int requested) {
        if (requested < 1 || source.cell().equals(target.cell()))
            throw new IllegalArgumentException("Invalid directed item transfer");
        var cursor = Optional.<ItemStores.Item>empty();
        if (source.access() == SlotAccess.READ_ONLY || target.access() != SlotAccess.INPUT_OUTPUT)
            return refuse(ItemStores.Result.DENIED, cursor);
        int stored = count(source.item());
        if (stored == 0) return refuse(ItemStores.Result.APPLIED, cursor);
        var item = source.item().orElseThrow();
        if (target.item().isPresent() && !codec.similar(item, target.item().orElseThrow()))
            return refuse(ItemStores.Result.FULL, cursor);
        int previous = count(target.item());
        int moved = Math.min(Math.min(stored, requested), Math.max(0, capacity(target, item) - previous));
        if (moved == 0) return refuse(ItemStores.Result.FULL, cursor);
        var after = amount(target.item().orElse(item), previous + moved);
        if (!accepts(target, after)) return refuse(ItemStores.Result.FILTERED, cursor);
        return new Plan(ItemStores.Result.APPLIED, List.of(
                new ItemStores.Change(source.cell(), source.item(), amount(item, stored - moved)),
                new ItemStores.Change(target.cell(), target.item(), after)), cursor, cursor);
    }

    /** Deterministic Shift/API route: compatible stacks first, then empty slots, exact remainder at source. */
    public Plan route(Slot source, List<Slot> targets, int requested) {
        Objects.requireNonNull(targets);
        if (requested < 1 || requested > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Transfer amount must be positive");
        if (source.access() == SlotAccess.READ_ONLY) return refuse(ItemStores.Result.DENIED, Optional.empty());
        int stored = count(source.item());
        if (stored == 0) return refuse(ItemStores.Result.APPLIED, Optional.empty());
        var seen = new HashSet<ItemStores.Cell>();
        seen.add(source.cell());
        for (var target : targets) {
            if (!seen.add(target.cell()))
                throw new IllegalArgumentException("Duplicate route cell");
            count(target.item());
        }
        var item = source.item().get();
        int remaining = Math.min(stored, requested), initial = remaining;
        var changes = new ArrayList<ItemStores.Change>();
        for (boolean empty : new boolean[] {false, true})
            for (var target : targets) {
                if (remaining == 0) break;
                if (target.access() != SlotAccess.INPUT_OUTPUT
                        || target.item().isEmpty() != empty
                        || !empty && !codec.similar(item, target.item().get())) continue;
                int previous = count(target.item()),
                        moved = Math.min(remaining, Math.max(0, capacity(target, item) - previous));
                if (moved == 0) continue;
                var after = amount(empty ? item : target.item().get(), previous + moved);
                if (!accepts(target, after)) continue;
                changes.add(new ItemStores.Change(target.cell(), target.item(), after));
                remaining -= moved;
            }
        if (remaining == initial) return refuse(ItemStores.Result.FULL, Optional.empty());
        changes.addFirst(
                new ItemStores.Change(
                        source.cell(),
                        source.item(),
                        amount(item, stored - (initial - remaining))));
        return new Plan(ItemStores.Result.APPLIED, changes, Optional.empty(), Optional.empty());
    }
}
