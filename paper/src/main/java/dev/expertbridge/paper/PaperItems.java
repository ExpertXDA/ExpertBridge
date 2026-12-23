package dev.expertbridge.paper;

import dev.expertbridge.api.*;
import dev.expertbridge.core.ItemTransfers;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.*;
import java.util.EnumMap;
import java.util.Optional;

/** Paper 1.21.11 full ItemStack codec. No lossy material/name reconstruction and no client item input. */
public final class PaperItems {
    public static final ActionId FORMAT = new ActionId("paper:itemstack_1.21.11");
    private static final EnumMap<Material, Optional<NamespacedKey>> EQUIPMENT_MODELS = new EnumMap<>(Material.class);

    private PaperItems() {}

    private static void thread() {
        if (!Bukkit.isPrimaryThread())
            throw new IllegalStateException("Paper item codec requires server thread");
    }

    public static ItemStores.Item encode(ItemStack stack) {
        thread();
        if (stack == null || stack.getType().isAir() || stack.getAmount() < 1)
            throw new IllegalArgumentException("Empty item must use Optional.empty()");
        try {
            return new ItemStores.Item(
                    FORMAT, (byte[]) ItemStack.class.getMethod("serializeAsBytes").invoke(stack));
        } catch (ReflectiveOperationException e) {
            throw unsupported(e);
        }
    }

    public static ItemStack decode(ItemStores.Item item) {
        thread();
        if (!FORMAT.equals(item.format()))
            throw new IllegalArgumentException(
                    "Unsupported full ItemStack format: " + item.format());
        try {
            var stack =
                    (ItemStack)
                            ItemStack.class
                                    .getMethod("deserializeBytes", byte[].class)
                                    .invoke(null, (Object) item.bytes());
            if (stack == null
                    || stack.getType().isAir()
                    || stack.getAmount() < 1
                    || stack.getAmount() > stack.getMaxStackSize())
                throw new IllegalArgumentException("Invalid stored ItemStack quantity");
            return stack;
        } catch (ReflectiveOperationException e) {
            throw unsupported(e);
        }
    }

    public static String json(ItemStack stack) {
        thread();
        if (stack == null || stack.getType().isAir()) return "";
        try {
            return Bukkit.getUnsafe()
                    .getClass()
                    .getMethod("serializeItemAsJson", ItemStack.class)
                    .invoke(Bukkit.getUnsafe(), stack)
                    .toString();
        } catch (ReflectiveOperationException e) {
            throw unsupported(e);
        }
    }

    static NamespacedKey defaultEquipmentModel(Material material) {
        thread();
        return EQUIPMENT_MODELS.computeIfAbsent(material, PaperItems::readEquipmentModel).orElse(null);
    }

    private static Optional<NamespacedKey> readEquipmentModel(Material material) {
        try {
            // A Bukkit ItemMeta only exposes item overrides. Read the carrier's native default from Paper.
            var component = Class.forName("io.papermc.paper.datacomponent.DataComponentType$Valued");
            var types = Class.forName("io.papermc.paper.datacomponent.DataComponentTypes");
            var defaultData = Material.class.getMethod("getDefaultData", component);
            var data = defaultData.invoke(material, types.getField("EQUIPPABLE").get(null));
            if (data == null) return Optional.empty();
            var equippable = Class.forName("io.papermc.paper.datacomponent.item.Equippable");
            var asset = equippable.getMethod("assetId").invoke(data);
            if (asset == null) return Optional.empty();
            var key = Class.forName("net.kyori.adventure.key.Key").getMethod("asString").invoke(asset);
            return Optional.of(NamespacedKey.fromString((String) key));
        } catch (ReflectiveOperationException e) {
            throw new UnsupportedOperationException("Paper 1.21.11 default equipment model unavailable", e);
        }
    }

    private static RuntimeException unsupported(ReflectiveOperationException e) {
        if (e instanceof InvocationTargetException invocation
                && invocation.getCause() instanceof RuntimeException cause) return cause;
        return new UnsupportedOperationException(
                "Full Paper 1.21.11 ItemStack codec unavailable", e);
    }

    public static ItemTransfers.Codec codec() {
        return new ItemTransfers.Codec() {
            public int count(ItemStores.Item item) {
                return decode(item).getAmount();
            }

            public int maximum(ItemStores.Item item) {
                return decode(item).getMaxStackSize();
            }

            public boolean similar(ItemStores.Item a, ItemStores.Item b) {
                return decode(a).isSimilar(decode(b));
            }

            public ItemStores.Item withCount(ItemStores.Item item, int count) {
                var stack = decode(item);
                if (count < 1 || count > stack.getMaxStackSize())
                    throw new IllegalArgumentException("Invalid item count");
                stack.setAmount(count);
                return encode(stack);
            }
        };
    }
}
