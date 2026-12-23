package dev.expertbridge.contentdemo;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ItemStores;
import dev.expertbridge.api.ItemStores.Cell;
import dev.expertbridge.api.ItemStores.Change;
import dev.expertbridge.api.ItemStores.Item;
import dev.expertbridge.api.ItemStores.Result;
import dev.expertbridge.paper.PaperContent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Storage and recipe commits for the demo. Pending output carries its deadline in the same commit as the ingredients. */
final class StationInventory implements AutoCloseable {
    private static final ActionId BENCH = DemoViews.id("bench");
    private static final Cell COPPER = new Cell(BENCH, "copper");
    private static final Cell QUARTZ = new Cell(BENCH, "quartz");
    private static final Cell OUTPUT = new Cell(BENCH, "output");
    private static final Cell PENDING = new Cell(BENCH, "pending");
    private static final List<Cell> CELLS = List.of(COPPER, QUARTZ, OUTPUT, PENDING);
    private static final int STORAGE_SLOTS = 36;
    private final ItemStores.Owner owner;
    private final Set<UUID> granted = new HashSet<>();
    private final NamespacedKey legacy;
    private final NamespacedKey settings;
    private final NamespacedKey deadline;

    record Snapshot(StationState state, Map<Cell, Optional<Item>> items) {}

    StationInventory(Plugin plugin, ItemStores stores) {
        legacy = new NamespacedKey(plugin, "bench");
        settings = new NamespacedKey(plugin, "bench_recipe");
        deadline = new NamespacedKey(plugin, "bench_deadline");
        owner = stores.register(DemoViews.NS);
        owner.define(new ItemStores.Group(BENCH, "Fabrication bench", List.of(
                new ItemStores.Slot("copper", "Copper input", StationState.CAPACITY, false,
                        i -> matches(i, Material.COPPER_INGOT)),
                new ItemStores.Slot("quartz", "Quartz catalyst", StationState.CAPACITY, false,
                        i -> matches(i, Material.QUARTZ)),
                new ItemStores.Slot("output", "Finished products", StationState.CAPACITY,
                        ItemStores.SlotAccess.OUTPUT_ONLY, i -> knownProduct(i)),
                new ItemStores.Slot("pending", "Batch in process", StationState.MAX_BATCH, true,
                        i -> knownProduct(i) && completion(decode(i)) > 0)),
                ItemStores.DeathPolicy.KEEP, ItemStores.ClosePolicy.RECOVERY));
    }

    Snapshot read(Player player) {
        var id = player.getUniqueId();
        if (!granted.contains(id)) {
            if (owner.availability(id, BENCH, true) != Result.APPLIED) return null;
            granted.add(id);
        }
        var current = owner.readPersonal(id, CELLS);
        if (current.result() != Result.APPLIED) return null;
        var data = player.getPersistentDataContainer();
        var old = data.get(legacy, PersistentDataType.LONG_ARRAY);
        if (old != null) {
            var before = new Snapshot(StationState.EMPTY, current.items());
            if (before.items().values().stream().anyMatch(Optional::isPresent)) return null;
            var state = StationState.read(old);
            if (apply(player, before, state) != Result.APPLIED) return null;
            select(player, state);
            data.remove(legacy);
            current = owner.readPersonal(id, CELLS);
            if (current.result() != Result.APPLIED) return null;
        }
        var preferences = data.get(settings, PersistentDataType.INTEGER_ARRAY);
        var chosen = StationState.EMPTY;
        if (preferences != null && preferences.length == 2 && preferences[0] >= 0
                && preferences[0] < StationState.Recipe.values().length
                && preferences[1] >= 1 && preferences[1] <= StationState.MAX_BATCH)
            chosen = chosen.select(preferences[0]).amount(preferences[1]);
        var items = current.items();
        var output = items.get(OUTPUT).map(StationInventory::decode).orElse(null);
        var pending = items.get(PENDING).map(StationInventory::decode).orElse(null);
        return new Snapshot(new StationState(count(items.get(COPPER)), count(items.get(QUARTZ)),
                amount(output), output == null ? 0 : product(output).ordinal(),
                pending == null ? chosen.recipe() : product(pending).ordinal(),
                chosen.amount(), amount(pending), pending == null ? 0 : completion(pending)), items);
    }

    void select(Player player, StationState state) {
        player.getPersistentDataContainer().set(settings, PersistentDataType.INTEGER_ARRAY,
                new int[]{state.recipe(), state.amount()});
    }

    Result apply(Player player, Snapshot before, StationState next) {
        var old = before.state();
        var changes = new ArrayList<Change>(CELLS.size());
        changes.add(replace(before, COPPER, old.copper() == next.copper() ? before.items().get(COPPER)
                : encode(Material.COPPER_INGOT, next.copper())));
        changes.add(replace(before, QUARTZ, old.quartz() == next.quartz() ? before.items().get(QUARTZ)
                : encode(Material.QUARTZ, next.quartz())));
        changes.add(replace(before, OUTPUT, old.output() == next.output() && old.outputRecipe() == next.outputRecipe()
                ? before.items().get(OUTPUT) : encode(next.product().result, next.output())));
        changes.add(replace(before, PENDING, old.pending() == next.pending() && old.completeAt() == next.completeAt()
                ? before.items().get(PENDING) : pending(next)));
        return owner.updatePersonal(player.getUniqueId(), changes);
    }

    int load(Player player, boolean copper, int maximum) {
        int remaining = maximum;
        var sample = new ItemStack(copper ? Material.COPPER_INGOT : Material.QUARTZ);
        for (int i = 0; i < STORAGE_SLOTS && remaining > 0; i++) {
            var original = player.getInventory().getItem(i);
            if (original == null || !original.isSimilar(sample)) continue;
            int amount = original.getAmount();
            if (owner.deposit(player.getUniqueId(), i, copper ? COPPER : QUARTZ, remaining) != Result.APPLIED) break;
            remaining -= amount - amount(player.getInventory().getItem(i));
        }
        return maximum - remaining;
    }

    int collect(Player player, StationState state) {
        var sample = new ItemStack(state.product().result);
        int remaining = state.output();
        for (int i = 0; i < STORAGE_SLOTS && remaining > 0; i++) {
            var before = player.getInventory().getItem(i);
            int amount = amount(before);
            if (amount > 0 && (!before.isSimilar(sample) || amount >= sample.getMaxStackSize())) continue;
            var result = owner.withdraw(player.getUniqueId(), OUTPUT, i, remaining);
            if (result == Result.FULL) continue;
            if (result != Result.APPLIED) break;
            remaining -= amount(player.getInventory().getItem(i)) - amount;
        }
        return state.output() - remaining;
    }

    Result click(Player player, String key, boolean right) {
        var cell = switch (key) {
            case "copper" -> COPPER;
            case "quartz" -> QUARTZ;
            case "output" -> OUTPUT;
            default -> null;
        };
        return cell == null ? Result.INVALID_SLOT : owner.click(player.getUniqueId(), cell, right);
    }

    void forget(UUID id) { granted.remove(id); }

    @Override public void close() {
        owner.close();
        granted.clear();
    }

    private static Change replace(Snapshot before, Cell cell, Optional<Item> after) {
        return new Change(cell, before.items().get(cell), after);
    }

    private Optional<Item> pending(StationState state) {
        if (!state.working()) return Optional.empty();
        var stack = new ItemStack(state.selected().result, state.pending());
        var meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(deadline, PersistentDataType.LONG, state.completeAt());
        stack.setItemMeta(meta);
        return Optional.of(PaperContent.encodeItem(stack));
    }

    private long completion(ItemStack stack) {
        return stack.getItemMeta().getPersistentDataContainer().getOrDefault(deadline, PersistentDataType.LONG, 0L);
    }

    private static boolean matches(Item item, Material material) {
        return decode(item).isSimilar(new ItemStack(material));
    }

    private static boolean knownProduct(Item item) {
        return product(decode(item)) != null;
    }

    private static StationState.Recipe product(ItemStack stack) {
        for (var recipe : StationState.Recipe.values()) if (stack.getType() == recipe.result) return recipe;
        return null;
    }

    private static int count(Optional<Item> item) { return item.map(StationInventory::decode).map(ItemStack::getAmount).orElse(0); }
    private static int amount(ItemStack stack) { return stack == null || stack.getType().isAir() ? 0 : stack.getAmount(); }
    private static ItemStack decode(Item item) { return PaperContent.decodeItem(item); }

    private static Optional<Item> encode(Material type, int amount) {
        return amount == 0 ? Optional.empty() : Optional.of(PaperContent.encodeItem(new ItemStack(type, amount)));
    }
}
