package dev.expertbridge.paper;

import static dev.expertbridge.api.ItemStores.PLAYER_INVENTORY;

import dev.expertbridge.api.ItemStores.*;
import dev.expertbridge.core.ItemJournal;
import dev.expertbridge.core.ItemTransfers;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;

/** Shared cells are journaled, with a playerdata checkpoint for native slot transfers. */
final class PaperSharedItemStores implements AutoCloseable {
    private static final int MAX_REQUESTS = 64;
    private static final int MAX_NATIVE_REQUESTS = 8;
    private static final byte[] EMPTY = new byte[0];
    private final BridgePlugin plugin;
    private final ItemTransfers transfers;
    private final Set<Request<?>> requests = new HashSet<>();
    private final Set<Cell> reserved = new HashSet<>();
    private final Set<UUID> actors = new HashSet<>();
    private final Set<UUID> unresolvedPlayers = ConcurrentHashMap.newKeySet();
    private CompletableFuture<ItemJournal> journal;
    private PaperSharedPlayerData playerData;
    private long retainedUpdates;
    private int nativeRequests;
    private boolean closed;
    private boolean reportedFailure;

    PaperSharedItemStores(BridgePlugin plugin, ItemTransfers transfers) {
        this.plugin = plugin;
        this.transfers = transfers;
    }

    private CompletableFuture<ItemJournal> journal() {
        if (journal == null) {
            try {
                playerData = new PaperSharedPlayerData(plugin);
            } catch (ReflectiveOperationException unsupported) {
                plugin.getLogger().log(Level.WARNING, "Native shared inventory checkpoints are unavailable", unsupported);
            }
            journal = ItemJournal.open(plugin.getDataFolder().toPath().resolve("shared-items")).thenCompose(storage ->
                    storage.recovery().thenCompose(intents -> recover(storage, intents)).handle((ignored, error) -> {
                        if (error != null) {
                            storage.close();
                            throw new CompletionException(error);
                        }
                        return storage;
                    }));
        }
        return journal;
    }

    private CompletableFuture<Void> recover(ItemJournal storage, List<ItemJournal.Intent> pending) {
        if (playerData == null) return CompletableFuture.completedFuture(null);
        CompletableFuture<Void> recovery = CompletableFuture.completedFuture(null);
        for (var intent : pending) {
            if (intent.domain() != ItemJournal.Domain.VANILLA) continue;
            var checkpoint = PaperSharedPlayerData.Checkpoint.decode(intent.participantEvidence());
            if (checkpoint.isEmpty()) continue;
            recovery = recovery.thenCompose(ignored -> recover(storage, intent, checkpoint.get()));
        }
        return recovery;
    }

    private CompletableFuture<Void> recover(ItemJournal storage, ItemJournal.Intent intent,
                                             PaperSharedPlayerData.Checkpoint checkpoint) {
        return playerData.inspect(checkpoint, intent.operation()).thenCompose(verdict -> {
            boolean applied = verdict == PaperSharedPlayerData.Verdict.AFTER;
            boolean neverApplied = verdict == PaperSharedPlayerData.Verdict.BEFORE && checkpoint.previousProcess();
            if (!applied && !neverApplied) {
                unresolvedPlayers.add(checkpoint.player());
                plugin.getLogger().warning("Shared item payment " + intent.operation()
                        + " remains reserved for player " + checkpoint.player());
                return CompletableFuture.completedFuture(null);
            }
            return storage.finishVanillaCheckpoint(intent.operation(), applied, intent.participantEvidence())
                    .thenAccept(outcome -> {
                        if (outcome != (applied ? ItemJournal.Outcome.COMMITTED : ItemJournal.Outcome.ABORTED))
                            throw new IllegalStateException("Unexpected shared playerdata recovery result " + outcome);
                        plugin.getLogger().info("Shared item payment " + intent.operation() + " recovered as " + outcome);
                    });
        });
    }

    CompletableFuture<SharedRead> read(List<Cell> cells, Supplier<Result> access) {
        if (closed) return CompletableFuture.completedFuture(refused(Result.DENIED));
        if (requests.size() >= MAX_REQUESTS)
            return CompletableFuture.completedFuture(refused(Result.BUSY));
        var request = new Request<>(refused(Result.DENIED), () -> {});
        requests.add(request);
        snapshot(cells).whenComplete((items, error) -> dispatch(() -> {
            if (!requests.contains(request)) return;
            if (error != null) {
                finish(request, refused(failure(error)));
                return;
            }
            var permission = access.get();
            finish(request, permission == Result.APPLIED
                    ? new SharedRead(Result.APPLIED, items) : refused(permission));
        }));
        return request.result.copy();
    }

    CompletableFuture<Result> transfer(UUID player, Cell from, Cell to, int amount,
                                       Supplier<Result> access, Function<Cell, Slot> definition,
                                       Predicate<Transaction> authorize, Consumer<Transaction> after) {
        return change(player, List.of(from, to), 0, access, items -> {
            return transfers.move(slot(from, items, definition), slot(to, items, definition), amount);
        }, authorize, after, null);
    }

    CompletableFuture<Result> transferNative(Player player, int index, Cell cell, int amount, boolean deposit,
                                              Supplier<Result> access, Function<Cell, Slot> definition,
                                              Predicate<Transaction> authorize, Consumer<Transaction> after) {
        if (!canSave())
            return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        var inventoryCell = new Cell(PLAYER_INVENTORY, Integer.toString(index));
        var participant = new NativeParticipant(player, transaction -> {
            var change = transaction.changes().stream().filter(entry -> entry.cell().equals(inventoryCell))
                    .findFirst().orElseThrow();
            var replacement = change.after().map(PaperItems::decode).orElse(null);
            return new NativeMutation(() -> inventoryItem(player, index).equals(change.before()), () -> {
                player.getInventory().setItem(index, replacement);
                return Result.APPLIED;
            }, null);
        });
        return change(player.getUniqueId(), List.of(cell), 0, access, items -> {
            var nativeSlot = new ItemTransfers.Slot(inventoryCell, inventoryItem(player, index), 99, false, item -> true);
            var sharedSlot = slot(cell, items, definition);
            return deposit ? transfers.move(nativeSlot, sharedSlot, amount)
                    : transfers.move(sharedSlot, nativeSlot, amount);
        }, authorize, after, participant);
    }

    CompletableFuture<Result> clickNative(Player player, Cell cell, Optional<Item> cursor, boolean right,
                                          Supplier<Result> access, Function<Cell, Slot> definition,
                                          Function<Transaction, NativeMutation> plan,
                                          Predicate<Transaction> authorize, Consumer<Transaction> after) {
        if (!canSave()) return CompletableFuture.completedFuture(Result.UNSUPPORTED);
        return change(player.getUniqueId(), List.of(cell), 0, access, items ->
                transfers.click(slot(cell, items, definition), cursor, right),
                authorize, after, new NativeParticipant(player, plan));
    }

    private boolean canSave() {
        journal();
        return playerData != null && playerData.canSave();
    }

    CompletableFuture<Result> update(UUID player, List<Cell> cells, List<Change> changes,
                                     Supplier<Result> access, Function<Cell, Slot> definition,
                                     Predicate<Transaction> authorize, Consumer<Transaction> after) {
        long retained = 256;
        for (var change : changes) {
            retained += 512L + change.before().map(Item::byteSize).orElse(0)
                    + change.after().map(Item::byteSize).orElse(0);
        }
        if (retained > ItemJournal.MAX_RETAINED_WORK_BYTES / 2)
            return CompletableFuture.completedFuture(Result.LIMIT);
        return change(player, cells, retained, access,
                items -> transfers.replace(changes, cell -> slot(cell, items, definition)),
                authorize, after, null);
    }

    private CompletableFuture<Result> change(UUID player, List<Cell> cells, long retained, Supplier<Result> access,
                                             Function<Map<Cell, Optional<Item>>, ItemTransfers.Plan> propose,
                                             Predicate<Transaction> authorize, Consumer<Transaction> after,
                                             NativeParticipant nativeSlot) {
        if (closed) return CompletableFuture.completedFuture(Result.DENIED);
        if (nativeSlot != null && unresolvedPlayers.contains(player))
            return CompletableFuture.completedFuture(Result.RECOVERY_REQUIRED);
        if (requests.size() >= MAX_REQUESTS || actors.contains(player)
                || (nativeSlot != null && nativeRequests >= MAX_NATIVE_REQUESTS)
                || retainedUpdates > ItemJournal.MAX_RETAINED_WORK_BYTES - retained
                || cells.stream().anyMatch(reserved::contains))
            return CompletableFuture.completedFuture(Result.BUSY);
        actors.add(player);
        reserved.addAll(cells);
        retainedUpdates += retained;
        if (nativeSlot != null) nativeRequests++;
        var request = new Request<>(Result.DENIED, () -> {
            reserved.removeAll(cells);
            actors.remove(player);
            retainedUpdates -= retained;
            if (nativeSlot != null) nativeRequests--;
        });
        requests.add(request);
        snapshot(cells).whenComplete((items, error) -> dispatch(() -> {
            if (!requests.contains(request)) return;
            if (error != null) {
                finish(request, failure(error));
                return;
            }
            if (nativeSlot != null && unresolvedPlayers.contains(player)) {
                finish(request, Result.RECOVERY_REQUIRED);
                return;
            }
            var allowed = access.get();
            if (allowed != Result.APPLIED) {
                finish(request, allowed);
                return;
            }
            try {
                var plan = propose.apply(items);
                if (!plan.changed()) {
                    finish(request, plan.result());
                    return;
                }
                var transaction = new Transaction(UUID.randomUUID(), player, plan.changes(),
                        plan.cursorBefore(), plan.cursorAfter());
                if (!authorize.test(transaction)) {
                    finish(request, Result.DENIED);
                    return;
                }
                var confirmed = access.get();
                if (confirmed != Result.APPLIED || closed) {
                    finish(request, closed ? Result.DENIED : confirmed);
                    return;
                }
                if (nativeSlot == null) commit(request, transaction, after);
                else prepareNative(request, transaction, nativeSlot, access, after);
            } catch (RuntimeException invalid) {
                plugin.getLogger().log(Level.WARNING, "Could not plan shared item transaction", invalid);
                finish(request, Result.FILTERED);
            }
        }));
        return request.result.copy();
    }

    private void commit(Request<Result> request, Transaction transaction, Consumer<Transaction> after) {
        var intent = intent(transaction, ItemJournal.Domain.BRIDGE_ONLY, EMPTY);
        var commit = journal().thenCompose(storage -> storage.commitInternal(intent));
        completeDurable(request, transaction, commit.handle((outcome, error) ->
                error == null ? result(outcome) : failure(error)), after);
    }

    private void prepareNative(Request<Result> request, Transaction transaction, NativeParticipant nativeSlot,
                               Supplier<Result> access, Consumer<Transaction> after) {
        var checkpoint = playerData.capture(nativeSlot.player());
        var mutation = nativeSlot.plan().apply(transaction);
        if (mutation.result() != Result.APPLIED) {
            finish(request, mutation.result());
            return;
        }
        if (!mutation.current().getAsBoolean()) {
            finish(request, Result.STATE_CHANGED);
            return;
        }
        if (mutation.adopt() == null) {
            reserveNative(request, transaction, nativeSlot, mutation, checkpoint, access, after);
            return;
        }
        adoptNativeCursor(request, transaction, nativeSlot, mutation, checkpoint, access, after);
    }

    private void adoptNativeCursor(Request<Result> request, Transaction transaction, NativeParticipant nativeSlot,
                                   NativeMutation mutation, PaperSharedPlayerData.Checkpoint checkpoint,
                                   Supplier<Result> access, Consumer<Transaction> after) {
        var actor = nativeSlot.player();
        var adopted = mutation.adopt().get();
        if (adopted != Result.APPLIED) {
            finish(request, adopted);
            return;
        }
        // A stack already carried by vanilla has no native playerdata representation. Make its
        // pre-transaction custody durable before an intent is allowed to change a shared cell.
        var baseline = UUID.randomUUID();
        try {
            playerData.writeMarker(actor, baseline.toString());
            actor.saveData();
        } catch (RuntimeException failedSave) {
            plugin.getLogger().log(Level.WARNING, "Could not save the original cursor for " + actor.getUniqueId(), failedSave);
            finish(request, Result.RECOVERY_REQUIRED);
            return;
        }
        playerData.awaitApplied(checkpoint, baseline).whenComplete((saved, error) -> dispatch(() -> {
            if (!requests.contains(request)) return;
            if (error != null || !saved) {
                finish(request, error == null ? Result.RECOVERY_REQUIRED : failure(error));
                return;
            }
            var permission = access.get();
            if (permission != Result.APPLIED) {
                finish(request, permission);
                return;
            }
            var baselineCheckpoint = new PaperSharedPlayerData.Checkpoint(checkpoint.player(), baseline, checkpoint.boot());
            reserveNative(request, transaction, nativeSlot, mutation, baselineCheckpoint, access, after);
        }));
    }

    private void reserveNative(Request<Result> request, Transaction transaction, NativeParticipant nativeSlot,
                               NativeMutation mutation, PaperSharedPlayerData.Checkpoint checkpoint,
                               Supplier<Result> access, Consumer<Transaction> after) {
        var intent = intent(transaction, ItemJournal.Domain.VANILLA, checkpoint.encode());
        playerData.inspect(checkpoint, intent.operation()).thenCompose(verdict -> {
            if (verdict != PaperSharedPlayerData.Verdict.BEFORE)
                return CompletableFuture.completedFuture(ItemJournal.Outcome.UNKNOWN_OPERATION);
            return journal.thenCompose(storage -> storage.prepare(intent));
        }).whenComplete((outcome, error) -> dispatch(() -> {
            if (!requests.contains(request)) return;
            if (error != null || outcome != ItemJournal.Outcome.PREPARED) {
                finish(request, error == null ? result(outcome) : failure(error));
                return;
            }
            unresolvedPlayers.add(transaction.player());
            var permission = access.get();
            try {
                if (permission == Result.APPLIED && !playerData.canSave()) permission = Result.UNSUPPORTED;
                if (permission == Result.APPLIED && (!mutation.current().getAsBoolean()
                        || !playerData.liveMarker(nativeSlot.player()).equals(checkpoint.before())))
                    permission = Result.STATE_CHANGED;
            } catch (RuntimeException invalid) {
                permission = Result.RECOVERY_REQUIRED;
            }
            if (permission != Result.APPLIED) {
                var refusal = permission;
                completeDurable(request, transaction, finalizeNative(intent, false, refusal, transaction.player()), after);
                return;
            }
            applyNative(request, transaction, nativeSlot, mutation, checkpoint, intent, after);
        }));
    }

    private void applyNative(Request<Result> request, Transaction transaction, NativeParticipant nativeSlot,
                             NativeMutation mutation, PaperSharedPlayerData.Checkpoint checkpoint,
                             ItemJournal.Intent intent, Consumer<Transaction> after) {
        try {
            var player = nativeSlot.player();
            // An unexpected exception mid-apply leaves a distinct marker. Recovery never guesses from it.
            playerData.writeMarker(player, "unresolved-" + transaction.operation());
            var outcome = mutation.apply().get();
            if (outcome != Result.APPLIED) {
                if (outcome == Result.STATE_CHANGED) {
                    playerData.restoreMarker(player, checkpoint);
                    completeDurable(request, transaction, finalizeNative(intent, false, outcome, transaction.player()), after);
                } else finish(request, Result.RECOVERY_REQUIRED);
                return;
            }
            playerData.writeMarker(player, transaction.operation().toString());
            player.saveData();
            var committed = playerData.awaitApplied(checkpoint, transaction.operation()).thenCompose(saved ->
                    saved ? finalizeNative(intent, true, Result.APPLIED, transaction.player())
                            : CompletableFuture.completedFuture(Result.RECOVERY_REQUIRED));
            completeDurable(request, transaction, committed, after);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Shared item payment requires recovery " + transaction.operation(), failure);
            finish(request, Result.RECOVERY_REQUIRED);
        }
    }

    private CompletableFuture<Result> finalizeNative(ItemJournal.Intent intent, boolean applied, Result success, UUID player) {
        return journal.thenCompose(storage -> storage.finishVanillaCheckpoint(
                intent.operation(), applied, intent.participantEvidence())).handle((outcome, error) -> {
            if (error != null || outcome != (applied ? ItemJournal.Outcome.COMMITTED : ItemJournal.Outcome.ABORTED)) {
                if (error != null) failure(error);
                return Result.RECOVERY_REQUIRED;
            }
            unresolvedPlayers.remove(player);
            return success;
        });
    }

    private void completeDurable(Request<Result> request, Transaction transaction,
                                 CompletableFuture<Result> durable, Consumer<Transaction> after) {
        // During shutdown the caller still observes the actual outcome of an accepted durable write.
        request.durable = durable;
        request.durable.thenAccept(result -> dispatch(() -> {
            if (!requests.contains(request)) return;
            if (result == Result.APPLIED) after.accept(transaction);
            finish(request, result);
        }));
    }

    private CompletableFuture<Map<Cell, Optional<Item>>> snapshot(List<Cell> requested) {
        return journal().thenCompose(storage -> storage.readUnreservedCells(
                requested.stream().map(PaperSharedItemStores::journalCell).toList())).thenApply(snapshot -> {
            var result = new LinkedHashMap<Cell, Optional<Item>>();
            for (var cell : requested) {
                var bytes = snapshot.get(journalCell(cell));
                result.put(cell, bytes.length == 0 ? Optional.empty() : Optional.of(new Item(PaperItems.FORMAT, bytes)));
            }
            return result;
        });
    }

    private static ItemTransfers.Slot slot(Cell cell, Map<Cell, Optional<Item>> items,
                                           Function<Cell, Slot> definition) {
        var slot = definition.apply(cell);
        return new ItemTransfers.Slot(cell, items.get(cell), slot.limit(), slot.access(), slot.accepts());
    }

    private static ItemJournal.Cell journalCell(Cell cell) {
        return new ItemJournal.Cell(cell.group().value(), cell.slot());
    }

    private static ItemJournal.Intent intent(Transaction transaction, ItemJournal.Domain domain, byte[] evidence) {
        var changes = transaction.changes().stream()
                .filter(change -> !change.cell().group().equals(PLAYER_INVENTORY))
                .map(change -> new ItemJournal.Change(journalCell(change.cell()),
                        bytes(change.before()), bytes(change.after()))).toList();
        return new ItemJournal.Intent(transaction.operation(), domain, changes, evidence);
    }

    private static byte[] bytes(Optional<Item> item) {
        return item.map(Item::bytes).orElse(EMPTY);
    }

    private static SharedRead refused(Result result) {
        return new SharedRead(result, Map.of());
    }

    private static Result result(ItemJournal.Outcome outcome) {
        return switch (outcome) {
            case COMMITTED, ALREADY_COMMITTED -> Result.APPLIED;
            case CONFLICT -> Result.STATE_CHANGED;
            case LOCKED -> Result.BUSY;
            default -> Result.RECOVERY_REQUIRED;
        };
    }

    private Result failure(Throwable error) {
        var cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof ItemJournal.ReservedCell) return Result.RECOVERY_REQUIRED;
        if (cause instanceof RejectedExecutionException) return Result.BUSY;
        if (cause instanceof IllegalArgumentException) return Result.LIMIT;
        synchronized (this) {
            if (!reportedFailure) {
                reportedFailure = true;
                plugin.getLogger().log(Level.WARNING, "Shared item journal needs attention", cause);
            }
        }
        return Result.RECOVERY_REQUIRED;
    }

    private void dispatch(Runnable handler) {
        try {
            Bukkit.getScheduler().runTask(plugin, handler);
        } catch (IllegalPluginAccessException disabled) {
            // close() resolves pending reads and forwards outcomes of accepted durable writes.
        }
    }

    private <T> void finish(Request<T> request, T result) {
        if (!requests.remove(request)) return;
        request.release.run();
        request.result.complete(result);
    }

    @Override
    public void close() {
        closed = true;
        for (var request : List.copyOf(requests)) close(request);
        if (journal != null) journal.thenAccept(ItemJournal::close);
    }

    private <T> void close(Request<T> request) {
        requests.remove(request);
        request.release.run();
        if (request.durable == null) request.result.complete(request.unavailable);
        else request.durable.thenAccept(request.result::complete);
    }

    private static Optional<Item> inventoryItem(Player player, int index) {
        var stack = player.getInventory().getItem(index);
        return stack == null || stack.getType().isAir() ? Optional.empty() : Optional.of(PaperItems.encode(stack));
    }

    private record NativeParticipant(Player player, Function<Transaction, NativeMutation> plan) {}

    record NativeMutation(Result result, BooleanSupplier current, Supplier<Result> apply, Supplier<Result> adopt) {
        NativeMutation(BooleanSupplier current, Supplier<Result> apply, Supplier<Result> adopt) {
            this(Result.APPLIED, current, apply, adopt);
        }

        static NativeMutation refuse(Result result) {
            return new NativeMutation(result, null, null, null);
        }
    }

    private static final class Request<T> {
        final CompletableFuture<T> result = new CompletableFuture<>();
        final T unavailable;
        final Runnable release;
        CompletableFuture<T> durable;

        Request(T unavailable, Runnable release) {
            this.unavailable = unavailable;
            this.release = release;
        }
    }
}
