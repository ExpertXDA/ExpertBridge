package dev.expertbridge.paper;

import dev.expertbridge.api.*;
import dev.expertbridge.core.ItemTransfers;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.*;

/** Paper 1.21.11 full ItemStack codec. No lossy material/name reconstruction and no client item input. */
public final class PaperItems {
    public static final ActionId FORMAT = new ActionId("paper:itemstack_1.21.11");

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
