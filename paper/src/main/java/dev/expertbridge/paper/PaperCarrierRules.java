package dev.expertbridge.paper;

import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Villager;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Crafter;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.SmithingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.StonecutterInventory;

/** Match actual inputs. A villager's advertised price has no custom item metadata. */
final class PaperCarrierRules implements Listener {
    private final PaperCustomItems items;

    PaperCarrierRules(PaperCustomItems items) {
        this.items = items;
    }

    // A material can be a crafting component or a bait even when vanilla would
    // use it as food, dye, fertilizer, a bottle or a throwable.
    private static boolean materialUse(Material material) {
        return material.isEdible() || switch (material) {
            case BONE_MEAL, GLASS_BOTTLE, EXPERIENCE_BOTTLE, EGG, SNOWBALL, ENDER_PEARL,
                    FIRE_CHARGE, FLINT_AND_STEEL, HONEYCOMB, WATER_BUCKET, LAVA_BUCKET -> true;
            default -> false;
        };
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void use(PlayerInteractEvent event) {
        var stack = event.getItem();
        if (stack != null && event.getAction().isRightClick() && materialUse(stack.getType())
                && items.marked(stack)) event.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void feed(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Animals || event.getRightClicked() instanceof Villager)) return;
        var stack = event.getPlayer().getInventory().getItem(event.getHand());
        if (materialUse(stack.getType()) && items.marked(stack)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void consume(PlayerItemConsumeEvent event) {
        if (materialUse(event.getItem().getType()) && items.marked(event.getItem())) event.setCancelled(true);
    }

    private boolean vanillaInput(Recipe recipe, ItemStack... matrix) {
        if (!(recipe instanceof Keyed keyed) || !NamespacedKey.MINECRAFT.equals(keyed.getKey().getNamespace()))
            return false;
        for (var input : matrix) if (items.marked(input)) return true;
        return false;
    }

    private boolean blockedTrade(MerchantInventory inventory, MerchantRecipe trade) {
        if (trade == null) return false;
        var costs = trade.getIngredients();
        for (int i = 0; i < 2; i++) {
            var actual = inventory.getItem(i);
            if (!items.marked(actual)) continue;
            boolean explicit = costs.stream().anyMatch(price -> items.marked(price) && price.isSimilar(actual));
            if (!explicit) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void trade(PlayerTradeEvent event) {
        if (event.getPlayer().getOpenInventory().getTopInventory() instanceof MerchantInventory inventory
                && blockedTrade(inventory, event.getTrade())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void result(InventoryClickEvent event) {
        if (event.getSlotType() != InventoryType.SlotType.RESULT) return;
        if (event.getClickedInventory() instanceof MerchantInventory inventory
                && blockedTrade(inventory, inventory.getSelectedRecipe())) {
            event.setCancelled(true);
            event.getWhoClicked().sendActionBar(net.kyori.adventure.text.Component.text(
                    "Для сделки нужен обычный предмет."));
        }
        if (event.getClickedInventory() instanceof StonecutterInventory inventory
                && items.marked(inventory.getInputItem()) && !items.marked(event.getCurrentItem()))
            event.setCancelled(true);
        if (event.getClickedInventory() instanceof AnvilInventory inventory && items.marked(inventory.getSecondItem()))
            event.setCancelled(true);
        if (event.getClickedInventory() instanceof SmithingInventory inventory && blockedSmithing(inventory))
            event.setCancelled(true);
        if (event.getClickedInventory() instanceof GrindstoneInventory inventory && blockedGrindstone(inventory))
            event.setCancelled(true);
    }

    private boolean blockedSmithing(SmithingInventory inventory) {
        return vanillaInput(inventory.getRecipe(), inventory.getInputTemplate(), inventory.getInputEquipment(),
                inventory.getInputMineral());
    }

    private boolean blockedGrindstone(GrindstoneInventory inventory) {
        return items.marked(inventory.getItem(0)) || items.marked(inventory.getItem(1));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void anvil(PrepareAnvilEvent event) {
        if (items.marked(event.getInventory().getSecondItem())) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void smithing(PrepareSmithingEvent event) {
        if (blockedSmithing(event.getInventory())) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void grindstone(PrepareGrindstoneEvent event) {
        if (blockedGrindstone(event.getInventory())) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void preview(PrepareItemCraftEvent event) {
        if (vanillaInput(event.getRecipe(), event.getInventory().getMatrix())
                && !items.marked(event.getInventory().getResult())) event.getInventory().setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void craft(CraftItemEvent event) {
        if (vanillaInput(event.getRecipe(), event.getInventory().getMatrix())
                && !items.marked(event.getCurrentItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void crafter(CrafterCraftEvent event) {
        if (event.getBlock().getState(false) instanceof Crafter crafter
                && vanillaInput(event.getRecipe(), crafter.getInventory().getStorageContents())
                && !items.marked(event.getResult())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void cook(BlockCookEvent event) {
        if (items.marked(event.getSource()) && !items.marked(event.getResult())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fuel(FurnaceBurnEvent event) {
        if (items.marked(event.getFuel())) event.setCancelled(true);
    }
}
