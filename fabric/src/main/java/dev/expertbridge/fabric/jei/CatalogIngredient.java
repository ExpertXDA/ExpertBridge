package dev.expertbridge.fabric.jei;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.registration.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Only server-declared variants use our ingredient type. Vanilla JEI interpreters stay intact. */
record CatalogIngredient(String provider, String variant, String identity, ItemStack stack,
                         Identifier key, ItemStack display) {
    CatalogIngredient(String provider, String variant, String identity, ItemStack stack) {
        this(provider, variant, identity, stack, key(provider, variant, identity, stack),
                dev.expertbridge.fabric.NativeCatalog.display(identity, stack));
    }
    static final IIngredientType<CatalogIngredient> TYPE = () -> CatalogIngredient.class;

    static void register(IModIngredientRegistration registration) {
        Codec<CatalogIngredient> codec = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("provider").forGetter(CatalogIngredient::provider),
                Codec.STRING.optionalFieldOf("variant", "").forGetter(item -> item.variant == null ? "" : item.variant),
                Codec.STRING.optionalFieldOf("identity", "").forGetter(item -> item.identity == null ? "" : item.identity),
                ItemStack.CODEC.fieldOf("stack").forGetter(CatalogIngredient::stack)
        ).apply(instance, CatalogIngredient::new));
        registration.register(TYPE, List.of(), new Helper(), new Renderer(), codec);
    }

    CatalogIngredient {
        if (variant != null && variant.isBlank()) variant = null;
        if (identity != null && identity.isBlank()) identity = null;
    }

    boolean custom() { return identity != null || variant != null; }

    private static Identifier key(String provider, String variant, String identity, ItemStack stack) {
        if (identity != null && !identity.isBlank()) return Identifier.parse(identity);
        if (variant == null || variant.isBlank()) return null;
        var carrier = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var model = Identifier.parse(variant);
        return Identifier.fromNamespaceAndPath(provider, carrier.getNamespace() + "/" + carrier.getPath()
                + "/" + model.getNamespace() + "/" + model.getPath());
    }

    boolean matches(ItemStack other) {
        if (identity != null)
            return (stack.is(other.getItem()) || display.is(other.getItem()))
                    && identity.equals(dev.expertbridge.fabric.NativeCatalog.identityOf(other));
        if (!stack.is(other.getItem())) return false;
        if (variant == null) return false;
        var model = other.get(DataComponents.ITEM_MODEL);
        if (model != null && model.toString().equals(variant)) return true;
        var data = other.get(DataComponents.CUSTOM_MODEL_DATA);
        return data != null && data.strings().contains(variant);
    }

    CatalogIngredient count(int count) {
        var copy = stack.copyWithCount(count);
        return new CatalogIngredient(provider, variant, identity, copy, key,
                display == stack ? copy : display.copyWithCount(count));
    }

    void add(IRecipeSlotBuilder slot) {
        if (!custom()) slot.add(stack);
        else slot.add(TYPE, this);
    }

    private static final class Helper implements IIngredientHelper<CatalogIngredient> {
        @Override public IIngredientType<CatalogIngredient> getIngredientType() { return TYPE; }
        @Override public String getDisplayName(CatalogIngredient item) { return item.stack.getHoverName().getString(); }
        @Override public Object getUid(CatalogIngredient item, UidContext context) { return item.key(); }
        @Override public Identifier getIdentifier(CatalogIngredient item) { return item.key(); }
        @Override public CatalogIngredient copyIngredient(CatalogIngredient item) { return item.count(item.stack.getCount()); }
        @Override public CatalogIngredient normalizeIngredient(CatalogIngredient item) { return item.count(1); }
        @Override public long getAmount(CatalogIngredient item) { return item.stack.getCount(); }
        @Override public CatalogIngredient copyWithAmount(CatalogIngredient item, long count) { return item.count(Math.toIntExact(count)); }
        @Override public String getErrorInfo(CatalogIngredient item) { return item.key().toString(); }
    }

    private static final class Renderer implements IIngredientRenderer<CatalogIngredient> {
        @Override public void render(GuiGraphics graphics, CatalogIngredient item) {
            graphics.renderItem(item.display, 0, 0);
            graphics.renderItemDecorations(Minecraft.getInstance().font, item.stack, 0, 0);
        }

        @Override public List<Component> getTooltip(CatalogIngredient item, TooltipFlag flag) {
            var client = Minecraft.getInstance();
            return item.stack.getTooltipLines(Item.TooltipContext.of(client.level), client.player, flag);
        }
    }
}
