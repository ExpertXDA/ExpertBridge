package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ItemStores;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.core.ItemTransfers;
import dev.expertbridge.core.PlayerSlotData;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

/** Personal slots and native inventory share one playerdata participant. */
final class PaperItemStores implements ItemStores, Listener, AutoCloseable {
    private static final int STORAGE_SLOTS = 36;
    private static final int CURSOR_MARKER = 0x45424331;
    private final Thread thread = Thread.currentThread();
    private final BridgePlugin plugin;
    private final String serverId;
    private final NamespacedKey key;
    private final NamespacedKey quarantineKey;
    private final boolean cursorThreading;
    private final ItemTransfers transfers = new ItemTransfers(PaperItems.codec());
    private final PaperSharedItemStores shared;
    private final Map<String, Registration> owners = new HashMap<>();
    private final Map<UUID, Grant> grants = new HashMap<>();
    private final Set<UUID> active = new HashSet<>();
    private final Set<UUID> quarantined = new HashSet<>();
    private final Map<UUID, CursorLease> cursors = new HashMap<>();
    private final Map<UUID, NativeClick> nativeClicksPending = new HashMap<>();
    private final Map<UUID, Object> sharedCursorRequests = new HashMap<>();
    private boolean closed;

    PaperItemStores(BridgePlugin plugin, String serverId) {
        this.plugin = plugin;
        this.serverId = serverId;
        key = new NamespacedKey(plugin, "personal_item_stores");
        quarantineKey = new NamespacedKey(plugin, "personal_item_stores_quarantined");
        cursorThreading = orderedInventoryEvents();
        shared = new PaperSharedItemStores(plugin, transfers);
    }

    private record Grant(Player player, Set<ActionId> groups) {}
    private record Snapshot(byte[] raw, PlayerSlotData.State state, Phase phase, Optional<Item> cursor) {}
    private record NativeSlot(int index, ItemStack before) {}
    private record CursorLease(InventoryView view) {}
    private record NativeClick(CursorLease lease, NativeSlot slot, ItemStack cursor, boolean right) {}

    @Override
    public Owner register(String namespace) {
        thread();
        if (closed) throw new IllegalStateException("Item stores are closed");
        new ActionId(Objects.requireNonNull(namespace) + ":registration");
        var owner = new Registration(namespace);
        if (owners.putIfAbsent(namespace, owner) != null)
            throw new IllegalStateException("Item store owner already registered: " + namespace);
        return owner;
    }

    @Override
    public Phase phase(UUID id) {
        thread();
        if (active.contains(id) || cursors.containsKey(id)) return Phase.IN_USE;
        var player = Bukkit.getPlayer(id);
        return player == null ? Phase.SETTLED : snapshot(player).phase();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        var player = event.getPlayer();
        if (Thread.currentThread() == thread) {
            settleCursor(player, false);
            forget(player);
        } else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> forget(player));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        var player = event.getPlayer();
        if (Thread.currentThread() == thread) restoreCursor(player);
        else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getPlayer(player.getUniqueId()) == player && player.isOnline()) restoreCursor(player);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void closeInventory(InventoryCloseEvent event) {
        if (Thread.currentThread() == thread && event.getPlayer() instanceof Player player) {
            settleCursor(player, event.getView(), event.getReason() == InventoryCloseEvent.Reason.PLAYER);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void openInventory(InventoryOpenEvent event) {
        if (Thread.currentThread() == thread && event.getPlayer() instanceof Player player)
            settleCursor(player, false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if (Thread.currentThread() == thread) settleCursor(event.getEntity(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void changeMode(PlayerGameModeChangeEvent event) {
        if (Thread.currentThread() == thread) settleCursor(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drag(InventoryDragEvent event) {
        if (Thread.currentThread() == thread && cursors.containsKey(event.getWhoClicked().getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void nativeClick(InventoryClickEvent event) {
        if (Thread.currentThread() != thread || !(event.getWhoClicked() instanceof Player player)) return;
        var id = player.getUniqueId();
        var lease = cursors.get(id);
        if (lease == null) return;
        event.setCancelled(true);
        int index = event.getSlot();
        if (lease.view() != event.getView() || !(event.getClickedInventory() instanceof PlayerInventory inventory)
                || inventory.getHolder() != player || index < 0 || index >= STORAGE_SLOTS
                || (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT)
                || nativeClicksPending.containsKey(id)) return;
        var click = new NativeClick(lease, new NativeSlot(index, nativeItem(player, index)),
                cursorItem(lease.view()), event.isRightClick());
        nativeClicksPending.put(id, click);
        // A cancelled vanilla inventory event finishes synchronizing its own slot first.
        Bukkit.getScheduler().runTask(plugin, () -> applyNativeClick(player, click));
    }

    private void forget(Player player) {
        grants.computeIfPresent(player.getUniqueId(), (id, grant) -> grant.player() == player ? null : grant);
    }

    @Override
    public void close() {
        thread();
        for (var entry : List.copyOf(cursors.entrySet())) {
            if (entry.getValue().view().getPlayer() instanceof Player player)
                settleCursor(player, entry.getValue().view(), false);
        }
        closed = true;
        shared.close();
        List.copyOf(owners.values()).forEach(Registration::close);
        grants.clear();
        nativeClicksPending.clear();
        sharedCursorRequests.clear();
    }

    private void thread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }

    private boolean orderedInventoryEvents() {
        try {
            // Parallel Leaf dispatches player inventory events on a world worker, beyond this
            // service's owner-thread transaction boundary.
            var option = Class.forName("org.dreeam.leaf.config.modules.async.SparklyPaperParallelWorldTicking");
            return !option.getField("enabled").getBoolean(null);
        } catch (ClassNotFoundException paper) {
            return true;
        } catch (ReflectiveOperationException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not determine Leaf inventory threading", failure);
            return false;
        }
    }

    private byte[] raw(Player player) {
        return player.getPersistentDataContainer().get(key, PersistentDataType.BYTE_ARRAY);
    }

    private Snapshot snapshot(Player player) {
        var pdc = player.getPersistentDataContainer();
        if (quarantined.contains(player.getUniqueId())
                || pdc.has(quarantineKey)) {
            return new Snapshot(null, null, Phase.RECOVERY_REQUIRED, Optional.empty());
        }
        if (pdc.has(key) && !pdc.has(key, PersistentDataType.BYTE_ARRAY))
            return new Snapshot(null, null, Phase.UNKNOWN_FORMAT, Optional.empty());
        byte[] raw = raw(player);
        try {
            var state = raw == null
                    ? PlayerSlotData.empty(player.getUniqueId(), serverId)
                    : PlayerSlotData.decode(raw, player.getUniqueId(), serverId);
            var cursor = state.phase() == PlayerSlotData.Phase.OPEN ? decodeCursor(state.before()) : Optional.<Item>empty();
            boolean ownedCursor = cursor.isPresent() && cursors.containsKey(player.getUniqueId());
            var phase = state.phase() == PlayerSlotData.Phase.SETTLED || ownedCursor
                    ? Phase.SETTLED : Phase.RECOVERY_REQUIRED;
            return new Snapshot(raw, state, phase, cursor);
        } catch (IOException invalid) {
            // Keep unknown versions and damaged payloads intact for recovery.
            return new Snapshot(raw, null, Phase.UNKNOWN_FORMAT, Optional.empty());
        }
    }

    private static Optional<Item> decodeCursor(byte[] evidence) {
        if (evidence.length <= Integer.BYTES || evidence.length > PlayerSlotData.MAX_ITEM + Integer.BYTES
                || ByteBuffer.wrap(evidence).getInt() != CURSOR_MARKER) return Optional.empty();
        return Optional.of(new Item(PaperItems.FORMAT, Arrays.copyOfRange(evidence, Integer.BYTES, evidence.length)));
    }

    private static byte[] cursorEvidence(Item item) {
        var bytes = item.bytes();
        return ByteBuffer.allocate(Integer.BYTES + bytes.length).putInt(CURSOR_MARKER).put(bytes).array();
    }

    private boolean available(Player player, ActionId group) {
        var grant = grants.get(player.getUniqueId());
        return grant != null && grant.player() == player && grant.groups().contains(group);
    }

    private static boolean playable(Player player) {
        var mode = player.getGameMode();
        return player.isOnline() && !player.isDead() && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE);
    }

    private static Optional<Item> stored(PlayerSlotData.State state, Cell cell) {
        var group = state.groups().get(cell.group());
        if (group == null) return Optional.empty();
        return group.item(cell.slot()).map(bytes -> new Item(PaperItems.FORMAT, bytes));
    }

    private static ItemStack nativeItem(Player player, int slot) {
        var stack = player.getInventory().getItem(slot);
        return stack == null || stack.getType().isAir() ? null : stack.clone();
    }

    private static ItemStack cursorItem(InventoryView view) {
        var stack = view.getCursor();
        return stack == null || stack.getType().isAir() ? null : stack.clone();
    }

    private static Optional<Item> item(ItemStack stack) {
        return Optional.ofNullable(stack).map(PaperItems::encode);
    }

    private void write(Player player, byte[] data) {
        var pdc = player.getPersistentDataContainer();
        if (data == null) pdc.remove(key);
        else pdc.set(key, PersistentDataType.BYTE_ARRAY, data);
    }

    private Result apply(Player player, Snapshot original, byte[] next, NativeSlot nativeSlot, ItemStack nativeAfter) {
        try {
            write(player, next);
            if (nativeSlot != null) player.getInventory().setItem(nativeSlot.index(), nativeAfter);
            return Result.APPLIED;
        } catch (RuntimeException failure) {
            try {
                write(player, original.raw());
                if (nativeSlot != null) player.getInventory().setItem(nativeSlot.index(), nativeSlot.before());
                plugin.getLogger().log(Level.WARNING, "Personal transfer rolled back", failure);
                return Result.STATE_CHANGED;
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
                return quarantine(player, failure);
            }
        }
    }

    private Result quarantine(Player player, RuntimeException failure) {
        quarantined.add(player.getUniqueId());
        try {
            player.getPersistentDataContainer().set(quarantineKey, PersistentDataType.BYTE, (byte) 1);
        } catch (RuntimeException mark) {
            failure.addSuppressed(mark);
        }
        plugin.getLogger().log(Level.SEVERE, "Personal item store requires recovery for " + player.getUniqueId(), failure);
        return Result.RECOVERY_REQUIRED;
    }

    private Result applyCarried(Player player, InventoryView view, Snapshot original, byte[] next,
                                NativeSlot nativeSlot, ItemStack nativeAfter, ItemStack cursorBefore, ItemStack cursorAfter) {
        var id = player.getUniqueId();
        try {
            write(player, next);
            if (nativeSlot != null) player.getInventory().setItem(nativeSlot.index(), nativeAfter);
            view.setCursor(cursorAfter);
            if (cursorAfter == null) cursors.remove(id);
            else cursors.put(id, new CursorLease(view));
            return Result.APPLIED;
        } catch (RuntimeException failure) {
            try {
                write(player, original.raw());
                if (nativeSlot != null) player.getInventory().setItem(nativeSlot.index(), nativeSlot.before());
                view.setCursor(cursorBefore);
                plugin.getLogger().log(Level.WARNING, "Managed cursor transfer rolled back", failure);
                return Result.STATE_CHANGED;
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
                return quarantine(player, failure);
            }
        }
    }

    private static byte[] encodeState(PlayerSlotData.State previous, Map<ActionId, PlayerSlotData.Group> groups,
                                      List<byte[]> recovery, Optional<Item> cursor) {
        return PlayerSlotData.encode(advanceState(previous, groups, recovery, cursor));
    }

    private static PlayerSlotData.State advanceState(PlayerSlotData.State previous, Map<ActionId, PlayerSlotData.Group> groups,
                                                      List<byte[]> recovery, Optional<Item> cursor) {
        if (cursor.isPresent() && (recovery.size() >= 4096 || previous.revision() >= Long.MAX_VALUE - 1))
            throw new IllegalArgumentException("No room to settle the managed cursor in recovery");
        var phase = cursor.isPresent() ? PlayerSlotData.Phase.OPEN : PlayerSlotData.Phase.SETTLED;
        var evidence = cursor.map(PaperItemStores::cursorEvidence).orElseGet(() -> new byte[0]);
        return new PlayerSlotData.State(previous.player(), previous.server(), phase,
                Math.incrementExact(previous.revision()), groups, recovery, evidence);
    }

    private static byte[] recovered(Snapshot snapshot) {
        var items = new ArrayList<>(snapshot.state().recovery());
        items.add(snapshot.cursor().orElseThrow().bytes());
        return encodeState(snapshot.state(), snapshot.state().groups(), items, Optional.empty());
    }

    private boolean matchesCursor(Player player, InventoryView view, Snapshot snapshot, ItemStack observed) {
        var lease = cursors.get(player.getUniqueId());
        if (lease == null) return snapshot.cursor().isEmpty();
        return lease.view() == view && snapshot.cursor().isPresent()
                && Objects.equals(PaperItems.decode(snapshot.cursor().orElseThrow()), observed);
    }

    private void restoreCursor(Player player) {
        var snapshot = snapshot(player);
        if (snapshot.cursor().isEmpty() || cursors.containsKey(player.getUniqueId())) return;
        try {
            if (cursorItem(player.getOpenInventory()) != null)
                throw new IllegalStateException("Login cursor and saved custody overlap");
            write(player, recovered(snapshot));
        } catch (RuntimeException failure) { quarantine(player, failure); }
    }

    private void settleCursor(Player player, boolean returnToInventory) {
        sharedCursorRequests.remove(player.getUniqueId());
        var lease = cursors.get(player.getUniqueId());
        if (lease != null) settleCursor(player, lease.view(), returnToInventory);
    }

    private void settleCursor(Player player, InventoryView view, boolean returnToInventory) {
        var id = player.getUniqueId();
        sharedCursorRequests.remove(id);
        var lease = cursors.get(id);
        if (lease == null || lease.view() != view) return;
        nativeClicksPending.remove(id);
        var before = snapshot(player);
        var carried = cursorItem(view);
        try {
            if (before.phase() != Phase.SETTLED || !matchesCursor(player, view, before, carried))
                throw new IllegalStateException("Native cursor changed while in Bridge custody");
            var target = returnToInventory && playable(player) ? destination(player, carried) : null;
            var next = target == null ? recovered(before)
                    : encodeState(before.state(), before.state().groups(), before.state().recovery(), Optional.empty());
            var after = target == null ? null : merge(target, carried);
            var outcome = applyCarried(player, view, before, next, target, after, carried, null);
            if (outcome == Result.STATE_CHANGED) {
                // A forced close is about to discard the menu. The saved escrow survives even if
                // its transient carrier can no longer be cleared, so do not allow automatic replay.
                quarantine(player, new IllegalStateException("Could not settle the cursor before closing its menu"));
            }
        } catch (RuntimeException failure) {
            quarantine(player, failure);
        } finally {
            cursors.remove(id, lease);
        }
    }

    private static NativeSlot destination(Player player, ItemStack item) {
        int empty = -1;
        for (int i = 0; i < STORAGE_SLOTS; i++) {
            var present = nativeItem(player, i);
            if (present == null) {
                if (empty < 0) empty = i;
            } else if (present.isSimilar(item) && present.getAmount() + item.getAmount() <= item.getMaxStackSize()) {
                return new NativeSlot(i, present);
            }
        }
        return empty < 0 ? null : new NativeSlot(empty, null);
    }

    private static ItemStack merge(NativeSlot target, ItemStack item) {
        var result = item.clone();
        if (target.before() != null) result.setAmount(item.getAmount() + target.before().getAmount());
        return result;
    }

    @Override
    public int recoveryStacks(UUID id) {
        thread();
        var player = Bukkit.getPlayer(id);
        if (player == null) return 0;
        var snapshot = snapshot(player);
        return snapshot.phase() == Phase.SETTLED ? snapshot.state().recovery().size() : 0;
    }

    @Override
    public Result claimRecovery(UUID id) {
        thread();
        var player = Bukkit.getPlayer(id);
        if (player == null) return Result.NO_PLAYER;
        if (!playable(player)) return Result.DENIED;
        if (cursors.containsKey(id) || !active.add(id)) return Result.BUSY;
        try {
            var snapshot = snapshot(player);
            if (snapshot.phase() != Phase.SETTLED) return Result.RECOVERY_REQUIRED;
            var items = new ArrayList<>(snapshot.state().recovery());
            if (items.isEmpty()) return Result.APPLIED;
            var item = PaperItems.decode(new Item(PaperItems.FORMAT, items.removeFirst()));
            var target = destination(player, item);
            if (target == null) return Result.FULL;
            var next = encodeState(snapshot.state(), snapshot.state().groups(), items, Optional.empty());
            return apply(player, snapshot, next, target, merge(target, item));
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Recovery claim failed", failure);
            return Result.RECOVERY_REQUIRED;
        } finally {
            active.remove(id);
        }
    }

    private void applyNativeClick(Player player, NativeClick click) {
        var id = player.getUniqueId();
        if (nativeClicksPending.get(id) != click) return;
        nativeClicksPending.remove(id);
        if (cursors.get(id) != click.lease()
                || Bukkit.getPlayer(id) != player || !playable(player) || !active.add(id)) return;
        try {
            var view = click.lease().view();
            var nativeSlot = click.slot();
            var snapshot = snapshot(player);
            if (snapshot.phase() != Phase.SETTLED || player.getOpenInventory() != view
                    || !Objects.equals(click.cursor(), cursorItem(view))
                    || !matchesCursor(player, view, snapshot, click.cursor())
                    || !Objects.equals(nativeSlot.before(), nativeItem(player, nativeSlot.index()))) return;
            var cell = new Cell(PLAYER_INVENTORY, Integer.toString(nativeSlot.index()));
            var slot = new ItemTransfers.Slot(cell, item(nativeSlot.before()), 99, false, ignored -> true);
            var plan = transfers.click(slot, item(click.cursor()), click.right());
            if (!plan.changed()) return;
            var next = encodeState(snapshot.state(), snapshot.state().groups(), snapshot.state().recovery(), plan.cursorAfter());
            var cursorAfter = plan.cursorAfter().map(PaperItems::decode).orElse(null);
            var itemAfter = plan.changes().getFirst().after().map(PaperItems::decode).orElse(null);
            applyCarried(player, view, snapshot, next, nativeSlot, itemAfter, click.cursor(), cursorAfter);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Native click could not settle the managed cursor", failure);
        } finally {
            active.remove(id);
        }
    }

    private PaperSharedItemStores.NativeMutation sharedCursorMutation(Player player, InventoryView view,
                                                                      ItemStack original, Transaction transaction) {
        var before = snapshot(player);
        if (before.phase() != Phase.SETTLED || !matchesCursor(player, view, before, original))
            return PaperSharedItemStores.NativeMutation.refuse(Result.RECOVERY_REQUIRED);
        try {
            Snapshot baseline = null;
            if (original != null && before.cursor().isEmpty()) {
                var state = advanceState(before.state(), before.state().groups(), before.state().recovery(),
                        transaction.cursorBefore());
                baseline = new Snapshot(PlayerSlotData.encode(state), state, Phase.SETTLED, transaction.cursorBefore());
            }
            var state = baseline == null ? before.state() : baseline.state();
            var next = encodeState(state, state.groups(), state.recovery(), transaction.cursorAfter());
            var after = transaction.cursorAfter().map(PaperItems::decode).orElse(null);
            var movement = new SharedCarried(player, view, original, before);
            return new PaperSharedItemStores.NativeMutation(movement::current, () -> movement.apply(next, after),
                    baseline == null ? null : movement.adoption(baseline));
        } catch (IllegalArgumentException | ArithmeticException limit) {
            return PaperSharedItemStores.NativeMutation.refuse(Result.LIMIT);
        }
    }

    private final class SharedCarried {
        private final Player player;
        private final InventoryView view;
        private final ItemStack original;
        private Snapshot state;

        SharedCarried(Player player, InventoryView view, ItemStack original, Snapshot state) {
            this.player = player;
            this.view = view;
            this.original = original;
            this.state = state;
        }

        boolean current() {
            return player.getOpenInventory() == view && Arrays.equals(state.raw(), raw(player))
                    && Objects.equals(original, cursorItem(view)) && matchesCursor(player, view, state, original);
        }

        Supplier<Result> adoption(Snapshot baseline) {
            return () -> {
                var result = apply(baseline.raw(), original);
                if (result == Result.APPLIED) state = baseline;
                return result;
            };
        }

        Result apply(byte[] next, ItemStack after) {
            return applyCarried(player, view, state, next, null, null, original, after);
        }
    }

    private final class Registration implements Owner {
        private final String namespace;
        private final Map<ActionId, Group> groups = new HashMap<>();
        private final Set<ActionId> sharedGroups = new HashSet<>();
        private final List<Consumer<Before>> before = new ArrayList<>();
        private final List<Consumer<Transaction>> after = new ArrayList<>();
        private boolean released;

        Registration(String namespace) { this.namespace = namespace; }

        @Override
        public void define(Group definition) {
            defineGroup(definition);
        }

        @Override
        public void defineShared(Group definition) {
            defineGroup(definition);
            sharedGroups.add(definition.id());
        }

        private void defineGroup(Group definition) {
            thread();
            if (released) throw new IllegalStateException("Item store owner closed");
            if (!definition.id().value().startsWith(namespace + ":") || definition.id().equals(PLAYER_INVENTORY))
                throw new IllegalArgumentException("Item store group is outside the owner namespace");
            if (definition.death() != DeathPolicy.KEEP)
                throw new IllegalArgumentException("Item stores currently require the KEEP death policy");
            if (groups.putIfAbsent(definition.id(), definition) != null)
                throw new IllegalArgumentException("Duplicate item store group");
        }

        @Override
        public Result availability(UUID id, ActionId group, boolean available) {
            thread();
            if (released || !groups.containsKey(group)) return Result.DENIED;
            var player = Bukkit.getPlayer(id);
            if (player == null) return Result.NO_PLAYER;
            if (available) {
                if (!sharedGroups.contains(group) && snapshot(player).phase() != Phase.SETTLED)
                    return Result.RECOVERY_REQUIRED;
                var current = grants.get(id);
                if (current == null || current.player() != player) {
                    current = new Grant(player, new HashSet<>());
                    grants.put(id, current);
                }
                current.groups().add(group);
            } else {
                grants.computeIfPresent(id, (ignored, grant) -> {
                    grant.groups().remove(group);
                    return grant.groups().isEmpty() ? null : grant;
                });
            }
            return Result.APPLIED;
        }

        private Slot definition(Cell cell) {
            var group = groups.get(cell.group());
            if (group == null) return null;
            return group.slots().stream().filter(slot -> slot.key().equals(cell.slot())).findFirst().orElse(null);
        }

        private Result access(Player player, Cell cell) {
            if (released || !groups.containsKey(cell.group()) || !available(player, cell.group())) return Result.DENIED;
            return definition(cell) == null ? Result.INVALID_SLOT : Result.APPLIED;
        }

        private Result sharedAccess(UUID id, Player expected, List<Cell> cells) {
            if (expected == null) return Result.NO_PLAYER;
            if (Bukkit.getPlayer(id) != expected) return Result.STATE_CHANGED;
            if (!playable(expected)) return Result.DENIED;
            for (var cell : cells) {
                var permission = access(expected, cell);
                if (permission != Result.APPLIED) return permission;
                if (!sharedGroups.contains(cell.group())) return Result.UNSUPPORTED;
            }
            return Result.APPLIED;
        }

        @Override
        public CompletableFuture<SharedRead> readShared(UUID id, List<Cell> cells) {
            thread();
            var requested = List.copyOf(cells);
            if (requested.isEmpty() || requested.size() > 256)
                return CompletableFuture.completedFuture(new SharedRead(Result.LIMIT, Map.of()));
            var player = Bukkit.getPlayer(id);
            var permission = sharedAccess(id, player, requested);
            if (permission != Result.APPLIED)
                return CompletableFuture.completedFuture(new SharedRead(permission, Map.of()));
            return shared.read(requested, () -> sharedAccess(id, player, requested));
        }

        @Override
        public CompletableFuture<Result> transferShared(UUID id, Cell from, Cell to, int amount) {
            thread();
            var cells = List.of(from, to);
            if (from.equals(to) || amount <= 0) return CompletableFuture.completedFuture(Result.INVALID_SLOT);
            var player = Bukkit.getPlayer(id);
            var permission = sharedAccess(id, player, cells);
            if (permission != Result.APPLIED) return CompletableFuture.completedFuture(permission);
            return shared.transfer(id, from, to, amount, () -> sharedAccess(id, player, cells),
                    this::definition, this::authorize, this::fireAfter);
        }

        @Override
        public CompletableFuture<Result> depositShared(UUID id, int index, Cell cell, int amount) {
            return moveSharedNative(id, index, cell, amount, true);
        }

        @Override
        public CompletableFuture<Result> withdrawShared(UUID id, Cell cell, int index, int amount) {
            return moveSharedNative(id, index, cell, amount, false);
        }

        @Override
        public CompletableFuture<Result> clickShared(UUID id, Cell cell, boolean right) {
            thread();
            if (!cursorThreading) return CompletableFuture.completedFuture(Result.UNSUPPORTED);
            var player = Bukkit.getPlayer(id);
            var cells = List.of(cell);
            var permission = sharedAccess(id, player, cells);
            if (permission != Result.APPLIED) return CompletableFuture.completedFuture(permission);
            var view = player.getOpenInventory();
            if (view.getType() != InventoryType.CRAFTING) return CompletableFuture.completedFuture(Result.DENIED);
            if (sharedCursorRequests.containsKey(id) || active.contains(id) || nativeClicksPending.containsKey(id))
                return CompletableFuture.completedFuture(Result.BUSY);
            var original = cursorItem(view);
            var token = new Object();
            Supplier<Result> allowed = () -> {
                var grant = sharedAccess(id, player, cells);
                if (grant != Result.APPLIED) return grant;
                if (sharedCursorRequests.get(id) != token || player.getOpenInventory() != view
                        || !Objects.equals(original, cursorItem(view))) return Result.STATE_CHANGED;
                if (active.contains(id) || nativeClicksPending.containsKey(id)) return Result.BUSY;
                return Result.APPLIED;
            };
            sharedCursorRequests.put(id, token);
            try {
                return shared.clickNative(player, cell, item(original), right, allowed, this::definition,
                                transaction -> sharedCursorMutation(player, view, original, transaction),
                                this::authorize, this::fireAfter)
                        .whenComplete((result, error) -> {
                            if (Thread.currentThread() == thread) sharedCursorRequests.remove(id, token);
                        });
            } catch (RuntimeException failure) {
                sharedCursorRequests.remove(id, token);
                throw failure;
            }
        }

        private CompletableFuture<Result> moveSharedNative(UUID id, int index, Cell cell, int amount, boolean deposit) {
            thread();
            if (!cursorThreading) return CompletableFuture.completedFuture(Result.UNSUPPORTED);
            if (index < 0 || index >= STORAGE_SLOTS || amount < 1)
                return CompletableFuture.completedFuture(Result.INVALID_SLOT);
            var player = Bukkit.getPlayer(id);
            var cells = List.of(cell);
            Supplier<Result> access = () -> {
                var permission = sharedAccess(id, player, cells);
                if (permission != Result.APPLIED) return permission;
                if (active.contains(id) || cursors.containsKey(id)) return Result.BUSY;
                return snapshot(player).phase() == Phase.SETTLED ? Result.APPLIED : Result.RECOVERY_REQUIRED;
            };
            var permission = access.get();
            if (permission != Result.APPLIED) return CompletableFuture.completedFuture(permission);
            return shared.transferNative(player, index, cell, amount, deposit, access,
                    this::definition, this::authorize, this::fireAfter);
        }

        @Override
        public CompletableFuture<Result> updateShared(UUID id, List<Change> changes) {
            thread();
            var requested = List.copyOf(changes);
            if (requested.isEmpty() || requested.size() > 256) return CompletableFuture.completedFuture(Result.LIMIT);
            var cells = requested.stream().map(Change::cell).toList();
            if (new HashSet<>(cells).size() != cells.size()) return CompletableFuture.completedFuture(Result.INVALID_SLOT);
            var player = Bukkit.getPlayer(id);
            var permission = sharedAccess(id, player, cells);
            if (permission != Result.APPLIED) return CompletableFuture.completedFuture(permission);
            return shared.update(id, cells, requested, () -> sharedAccess(id, player, cells),
                    this::definition, this::authorize, this::fireAfter);
        }

        private Result personalAccess(Player player, Cell cell) {
            var permission = access(player, cell);
            if (permission == Result.APPLIED && sharedGroups.contains(cell.group())) return Result.UNSUPPORTED;
            return permission;
        }

        @Override
        public Read read(UUID id, Cell cell) {
            thread();
            var player = Bukkit.getPlayer(id);
            if (player == null) return new Read(Result.NO_PLAYER, Optional.empty());
            var access = personalAccess(player, cell);
            if (access != Result.APPLIED) return new Read(access, Optional.empty());
            var snapshot = snapshot(player);
            return snapshot.phase() == Phase.SETTLED
                    ? new Read(Result.APPLIED, stored(snapshot.state(), cell))
                    : new Read(Result.RECOVERY_REQUIRED, Optional.empty());
        }

        @Override
        public PersonalRead readPersonal(UUID id, List<Cell> cells) {
            thread();
            var requested = List.copyOf(cells);
            if (requested.isEmpty() || requested.size() > 256) return new PersonalRead(Result.LIMIT, Map.of());
            if (new HashSet<>(requested).size() != requested.size())
                return new PersonalRead(Result.INVALID_SLOT, Map.of());
            var player = Bukkit.getPlayer(id);
            if (player == null) return new PersonalRead(Result.NO_PLAYER, Map.of());
            var access = personalAccess(player, requested);
            if (access != Result.APPLIED) return new PersonalRead(access, Map.of());
            var snapshot = snapshot(player);
            if (snapshot.phase() != Phase.SETTLED) return new PersonalRead(Result.RECOVERY_REQUIRED, Map.of());
            var items = new HashMap<Cell, Optional<Item>>(requested.size());
            for (var cell : requested) items.put(cell, stored(snapshot.state(), cell));
            return new PersonalRead(Result.APPLIED, items);
        }

        @Override
        public Result updatePersonal(UUID id, List<Change> changes) {
            thread();
            var requested = List.copyOf(changes);
            if (requested.isEmpty() || requested.size() > 256) return Result.LIMIT;
            var cells = requested.stream().map(Change::cell).toList();
            if (new HashSet<>(cells).size() != cells.size()) return Result.INVALID_SLOT;
            var player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) return Result.NO_PLAYER;
            var access = personalAccess(player, cells);
            if (access != Result.APPLIED) return access;
            if (!active.add(id)) return Result.BUSY;
            try {
                var snapshot = snapshot(player);
                if (snapshot.phase() != Phase.SETTLED) return Result.RECOVERY_REQUIRED;
                var plan = transfers.replace(requested, cell -> slot(snapshot.state(), cell, null));
                if (!plan.changed()) return plan.result();
                var permission = personalAccess(player, cells);
                if (permission != Result.APPLIED) return permission;
                byte[] next;
                try {
                    next = encode(snapshot.state(), plan.changes());
                } catch (IllegalArgumentException | ArithmeticException limit) {
                    return Result.LIMIT;
                }
                var transaction = new Transaction(UUID.randomUUID(), id, plan.changes(),
                        Optional.empty(), Optional.empty());
                if (!authorize(transaction)) return Result.DENIED;
                if (Bukkit.getPlayer(id) != player || !player.isOnline()) return Result.STATE_CHANGED;
                permission = personalAccess(player, cells);
                if (permission != Result.APPLIED) return permission;
                var current = snapshot(player);
                if (current.phase() != Phase.SETTLED) return Result.RECOVERY_REQUIRED;
                if (!Arrays.equals(snapshot.raw(), current.raw())) return Result.STATE_CHANGED;
                var applied = apply(player, snapshot, next, null, null);
                if (applied == Result.APPLIED) fireAfter(transaction);
                return applied;
            } catch (RuntimeException invalid) {
                plugin.getLogger().log(Level.WARNING, "Could not plan personal item transaction", invalid);
                return Result.FILTERED;
            } finally {
                active.remove(id);
            }
        }

        private Result personalAccess(Player player, List<Cell> cells) {
            for (var cell : cells) {
                if (nativeCell(cell)) return Result.INVALID_SLOT;
                var access = personalAccess(player, cell);
                if (access != Result.APPLIED) return access;
            }
            return Result.APPLIED;
        }

        @Override
        public Result transfer(UUID id, Cell from, Cell to, int amount) {
            return move(id, from, to, -1, amount);
        }

        @Override
        public Result deposit(UUID id, int slot, Cell to, int amount) {
            thread();
            if (slot < 0 || slot >= STORAGE_SLOTS) return Result.INVALID_SLOT;
            return move(id, inventoryCell(slot), to, slot, amount);
        }

        @Override
        public Result withdraw(UUID id, Cell from, int slot, int amount) {
            thread();
            if (slot < 0 || slot >= STORAGE_SLOTS) return Result.INVALID_SLOT;
            return move(id, from, inventoryCell(slot), slot, amount);
        }

        @Override
        public Result click(UUID id, Cell cell, boolean right) {
            thread();
            if (!cursorThreading) return Result.UNSUPPORTED;
            var player = Bukkit.getPlayer(id);
            if (player == null) return Result.NO_PLAYER;
            var view = player.getOpenInventory();
            if (!playable(player) || view.getType() != InventoryType.CRAFTING) return Result.DENIED;
            var permission = personalAccess(player, cell);
            if (permission != Result.APPLIED) return permission;
            if (nativeClicksPending.containsKey(id) || !active.add(id)) return Result.BUSY;
            try {
                var snapshot = snapshot(player);
                var original = cursorItem(view);
                if (snapshot.phase() != Phase.SETTLED || !matchesCursor(player, view, snapshot, original))
                    return Result.RECOVERY_REQUIRED;
                var plan = transfers.click(slot(snapshot.state(), cell, null), item(original), right);
                if (!plan.changed()) return plan.result();
                if (released) return Result.DENIED;
                var transaction = new Transaction(UUID.randomUUID(), id, plan.changes(), plan.cursorBefore(), plan.cursorAfter());
                byte[] next;
                try {
                    next = encodeState(snapshot.state(), updatedGroups(snapshot.state(), plan.changes()),
                            snapshot.state().recovery(), plan.cursorAfter());
                } catch (IllegalArgumentException | ArithmeticException limit) {
                    return Result.LIMIT;
                }
                var cursorAfter = plan.cursorAfter().map(PaperItems::decode).orElse(null);
                if (!authorize(transaction)) return Result.DENIED;
                if (Bukkit.getPlayer(id) != player || !playable(player) || player.getOpenInventory() != view
                        || !Objects.equals(original, cursorItem(view)) || !Arrays.equals(snapshot.raw(), raw(player)))
                    return Result.STATE_CHANGED;
                if (personalAccess(player, cell) != Result.APPLIED) return Result.DENIED;
                var applied = applyCarried(player, view, snapshot, next, null, null, original, cursorAfter);
                if (applied != Result.APPLIED) return applied;
                fireAfter(transaction);
                return Result.APPLIED;
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Personal cursor transfer failed", failure);
                return Result.RECOVERY_REQUIRED;
            } finally {
                active.remove(id);
            }
        }

        private Cell inventoryCell(int slot) {
            return new Cell(PLAYER_INVENTORY, Integer.toString(slot));
        }

        private Result move(UUID id, Cell from, Cell to, int nativeIndex, int amount) {
            thread();
            Objects.requireNonNull(from);
            Objects.requireNonNull(to);
            if (from.equals(to) || amount <= 0) return Result.INVALID_SLOT;
            if (nativeIndex < 0 && (nativeCell(from) || nativeCell(to))) return Result.INVALID_SLOT;
            if (nativeIndex >= 0 && nativeCell(from) && nativeCell(to)) return Result.INVALID_SLOT;
            var player = Bukkit.getPlayer(id);
            if (player == null) return Result.NO_PLAYER;
            if (!playable(player)) return Result.DENIED;
            for (var cell : List.of(from, to)) {
                if (nativeCell(cell)) continue;
                var access = personalAccess(player, cell);
                if (access != Result.APPLIED) return access;
            }
            if (!active.add(id)) return Result.BUSY;
            try {
                var snapshot = snapshot(player);
                if (snapshot.phase() != Phase.SETTLED) return Result.RECOVERY_REQUIRED;
                var nativeSlot = nativeIndex < 0 ? null : new NativeSlot(nativeIndex, nativeItem(player, nativeIndex));
                var plan = transfers.move(slot(snapshot.state(), from, nativeSlot),
                        slot(snapshot.state(), to, nativeSlot), amount);
                if (!plan.changed()) return plan.result();
                if (released) return Result.DENIED;
                var transaction = new Transaction(UUID.randomUUID(), id, plan.changes(), Optional.empty(), Optional.empty());
                byte[] next;
                try {
                    next = encode(snapshot.state(), plan.changes());
                } catch (IllegalArgumentException | ArithmeticException limit) {
                    return Result.LIMIT;
                }
                var nativeAfter = nativeSlot == null ? null : plan.changes().stream()
                        .filter(change -> nativeCell(change.cell())).findFirst().orElseThrow()
                        .after().map(PaperItems::decode).orElse(null);
                if (!authorize(transaction)) return Result.DENIED;
                if (Bukkit.getPlayer(id) != player || !playable(player) || (nativeSlot != null
                        && !Objects.equals(nativeSlot.before(), nativeItem(player, nativeSlot.index())))
                        || !Arrays.equals(snapshot.raw(), raw(player))) return Result.STATE_CHANGED;
                for (var cell : List.of(from, to)) {
                    if (!nativeCell(cell) && personalAccess(player, cell) != Result.APPLIED) return Result.DENIED;
                }
                var applied = apply(player, snapshot, next, nativeSlot, nativeAfter);
                if (applied != Result.APPLIED) return applied;
                fireAfter(transaction);
                return Result.APPLIED;
            } catch (RuntimeException invalid) {
                plugin.getLogger().log(Level.WARNING, "Personal item store transfer failed", invalid);
                return Result.RECOVERY_REQUIRED;
            } finally {
                active.remove(id);
            }
        }

        private boolean authorize(Transaction transaction) {
            var event = new Before(transaction);
            for (var listener : List.copyOf(before)) {
                try { listener.accept(event); }
                catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Item store before listener failed", failure);
                    return false;
                }
                if (event.cancelled()) return false;
            }
            return !released;
        }

        private void fireAfter(Transaction transaction) {
            for (var listener : List.copyOf(after)) {
                try { listener.accept(transaction); }
                catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Item store after listener failed", failure);
                }
            }
        }

        private ItemTransfers.Slot slot(PlayerSlotData.State state, Cell cell, NativeSlot nativeSlot) {
            if (nativeCell(cell)) {
                var item = Optional.ofNullable(nativeSlot.before()).map(PaperItems::encode);
                return new ItemTransfers.Slot(cell, item, 99, false, ignored -> true);
            }
            var definition = definition(cell);
            return new ItemTransfers.Slot(cell, stored(state, cell), definition.limit(), definition.access(),
                    definition.accepts());
        }

        private byte[] encode(PlayerSlotData.State state, List<Change> changes) {
            return PlayerSlotData.encode(new PlayerSlotData.State(state.player(), state.server(), state.phase(),
                    Math.incrementExact(state.revision()), updatedGroups(state, changes), state.recovery(), state.before()));
        }

        private Map<ActionId, PlayerSlotData.Group> updatedGroups(PlayerSlotData.State state, List<Change> changes) {
            var next = new LinkedHashMap<>(state.groups());
            var changedGroups = new LinkedHashMap<ActionId, Map<String, byte[]>>();
            for (var change : changes) {
                var cell = change.cell();
                if (nativeCell(cell)) continue;
                var items = changedGroups.computeIfAbsent(cell.group(), id -> {
                    var previous = next.get(id);
                    return previous == null ? new LinkedHashMap<>() : previous.items();
                });
                if (change.after().isPresent()) items.put(cell.slot(), change.after().orElseThrow().bytes());
                else items.remove(cell.slot());
            }
            changedGroups.forEach((id, items) -> {
                if (items.isEmpty()) next.remove(id);
                else {
                    var group = groups.get(id);
                    next.put(id, new PlayerSlotData.Group(group.title(), group.death(), group.close(), items));
                }
            });
            return next;
        }

        private boolean nativeCell(Cell cell) { return cell.group().equals(PLAYER_INVENTORY); }

        @Override
        public Subscription before(Consumer<Before> listener) { return subscribe(before, listener); }

        @Override
        public Subscription after(Consumer<Transaction> listener) { return subscribe(after, listener); }

        private <T> Subscription subscribe(List<Consumer<T>> listeners, Consumer<T> listener) {
            thread();
            if (released) throw new IllegalStateException("Item store owner closed");
            listeners.add(Objects.requireNonNull(listener));
            return () -> {
                thread();
                listeners.remove(listener);
            };
        }

        @Override
        public void close() {
            thread();
            if (released) return;
            released = true;
            owners.remove(namespace, this);
            grants.values().removeIf(grant -> {
                grant.groups().removeAll(groups.keySet());
                return grant.groups().isEmpty();
            });
            groups.clear();
            sharedGroups.clear();
            before.clear();
            after.clear();
        }
    }
}
