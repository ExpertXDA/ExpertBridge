package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;
import dev.expertbridge.core.ItemTransfers;
import dev.expertbridge.paper.PaperItems;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Isolated proof of the Paper cursor path, not the durable storage implementation. */
final class InventoryProbe implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Uis.Owner owner;
    private final Set<UUID> granted = new HashSet<>();
    private final Map<UUID, ItemStack> contents = new HashMap<>();
    private final ItemTransfers transfers = new ItemTransfers(PaperItems.codec());

    InventoryProbe(JavaPlugin plugin, Uis service) {
        this.plugin = plugin;
        owner = service.register("inventoryproof");
        owner.onAction(this::action);
        owner.onReady(event -> plugin.getLogger().info("SLOT_READY"));
    }

    void open(Player player) {
        granted.add(player.getUniqueId());
        if (!owner.inventory(player.getUniqueId(), document(player.getUniqueId())))
            throw new IllegalStateException("Inventory grant rejected");
    }

    private void action(Uis.Action event) {
        var player = Bukkit.getPlayer(event.player());
        if (player == null) return;
        if (!granted.contains(event.player())
                || !owner.current(event.player(), event.session(), event.revision())
                || player.getOpenInventory().getType() != InventoryType.CRAFTING
                || !Set.of(GameMode.SURVIVAL, GameMode.ADVENTURE).contains(player.getGameMode())) {
            plugin.getLogger()
                    .info(
                            "SLOT_PROOF_REJECT granted="
                                    + granted.contains(event.player())
                                    + " current="
                                    + owner.current(
                                            event.player(), event.session(), event.revision())
                                    + " type="
                                    + player.getOpenInventory().getType()
                                    + " mode="
                                    + player.getGameMode());
            return;
        }
        ItemStack
                originalSlot =
                        contents.getOrDefault(event.player(), new ItemStack(Material.AIR)).clone(),
                originalCursor = player.getItemOnCursor().clone();
        var slotData =
                originalSlot.getType().isAir()
                        ? Optional.<ItemStores.Item>empty()
                        : Optional.of(PaperItems.encode(originalSlot));
        var cursorData =
                originalCursor.getType().isAir()
                        ? Optional.<ItemStores.Item>empty()
                        : Optional.of(PaperItems.encode(originalCursor));
        var plan =
                transfers.click(
                        new ItemTransfers.Slot(
                                new ItemStores.Cell(
                                        new ActionId("inventoryproof:personal"), "slot"),
                                slotData,
                                99,
                                false,
                                item -> true),
                        cursorData,
                        event.value().equals("R"));
        if (!plan.changed()) return;
        ItemStack
                slot =
                        plan.changes()
                                .getFirst()
                                .after()
                                .map(PaperItems::decode)
                                .orElseGet(() -> new ItemStack(Material.AIR)),
                cursor =
                        plan.cursorAfter()
                                .map(PaperItems::decode)
                                .orElseGet(() -> new ItemStack(Material.AIR));
        // Validate the complete outbound item representation before changing either participant.
        var previous = contents.get(event.player());
        contents.put(event.player(), slot.clone());
        final UiDocument next;
        try {
            next = document(event.player());
        } catch (RuntimeException e) {
            if (previous == null) contents.remove(event.player());
            else contents.put(event.player(), previous);
            throw e;
        }
        if (!owner.update(event.player(), event.session(), next)) {
            if (previous == null) contents.remove(event.player());
            else contents.put(event.player(), previous);
            return;
        }
        player.setItemOnCursor(cursor);
        player.updateInventory();
        plugin.getLogger()
                .info(
                        "SLOT_PROOF slot="
                                + slot.getType()
                                + ":"
                                + slot.getAmount()
                                + " cursor="
                                + cursor.getType()
                                + ":"
                                + cursor.getAmount());
    }

    private UiDocument document(UUID player) {
        var item = contents.getOrDefault(player, new ItemStack(Material.AIR));
        String json = PaperItems.json(item);
        var slot =
                new UiDocument.Node(
                        "slot",
                        UiDocument.Kind.ITEM_SLOT,
                        new UiDocument.Bounds(0, 0, 18, 18),
                        json,
                        new ActionId("inventoryproof:slot"),
                        true,
                        List.of());
        return new UiDocument(
                new ActionId("inventoryproof:personal"),
                UiDocument.SCHEMA,
                slot,
                UiDocument.Surface.PLAYER_INVENTORY);
    }

    public void close() {
        owner.close();
        for (var e : contents.entrySet())
            if (!e.getValue().getType().isAir()) {
                var player = Bukkit.getPlayer(e.getKey());
                if (player != null) {
                    var left = player.getInventory().addItem(e.getValue().clone());
                    for (var item : left.values())
                        player.getWorld().dropItem(player.getLocation(), item);
                }
            }
        contents.clear();
        granted.clear();
    }
}
