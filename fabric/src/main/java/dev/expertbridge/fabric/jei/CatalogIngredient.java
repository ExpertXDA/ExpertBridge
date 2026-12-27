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
record CatalogIngredient(String provider, String variant, ItemStack stack) {
    static final IIngredientType<CatalogIngredient> TYPE = () -> CatalogIngredient.class;

    static void register(IModIngredientRegistration registration) {
        Codec<CatalogIngredient> codec = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("provider").forGetter(CatalogIngredient::provider),
                Codec.STRING.fieldOf("variant").forGetter(CatalogIngredient::variant),
                ItemStack.CODEC.fieldOf("stack").forGetter(CatalogIngredient::stack)
        ).apply(instance, CatalogIngredient::new));
        registration.register(TYPE, List.of(), new Helper(), new Renderer(), codec);
    }

    Identifier key() {
        var carrier = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var model = Identifier.parse(variant);
        return Identifier.fromNamespaceAndPath(provider, carrier.getNamespace() + "/" + carrier.getPath()
                + "/" + model.getNamespace() + "/" + model.getPath());
    }

    boolean matches(ItemStack other) {
        if (variant == null || !stack.is(other.getItem())) return false;
        var model = other.get(DataComponents.ITEM_MODEL);
        if (model != null && model.toString().equals(variant)) return true;
        var data = other.get(DataComponents.CUSTOM_MODEL_DATA);
        return data != null && data.strings().contains(variant);
    }

    CatalogIngredient count(int count) {
        return new CatalogIngredient(provider, variant, stack.copyWithCount(count));
    }

    void add(IRecipeSlotBuilder slot) {
        if (variant == null) slot.add(stack);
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
            graphics.renderItem(item.stack, 0, 0);
            graphics.renderItemDecorations(Minecraft.getInstance().font, item.stack, 0, 0);
        }

        @Override public List<Component> getTooltip(CatalogIngredient item, TooltipFlag flag) {
            var client = Minecraft.getInstance();
            return item.stack.getTooltipLines(Item.TooltipContext.of(client.level), client.player, flag);
        }
    }
}
