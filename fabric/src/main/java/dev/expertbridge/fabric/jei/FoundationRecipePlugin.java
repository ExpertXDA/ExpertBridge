package dev.expertbridge.fabric.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.advanced.ISimpleRecipeManagerPlugin;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.recipe.types.IRecipeHolderType;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import dev.expertbridge.fabric.jei.FoundationRecipes.Recipe;

import java.math.BigDecimal;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class FoundationRecipePlugin implements IModPlugin {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("expertbridge", "foundation_jei");
    private static final String FALLBACK = "foundation";
    private static final String DROPS = "mob_drops";
    private static final Map<String, Category> CATEGORIES = categories();
    private static final Pattern GEAR = Pattern.compile("(?:copper|iron|golden|diamond|netherite|leather|chainmail)_"
            + "(?:sword|spear|axe|pickaxe|shovel|hoe|helmet|chestplate|leggings|boots)");
    // JEI supplies these interpreters, including potion, trim, and banner-related components.
    private static final Set<String> JEI_SUBTYPES = Set.of("tipped_arrow", "potion", "splash_potion", "lingering_potion",
            "enchanted_book", "light", "painting", "goat_horn", "firework_rocket", "firework_star", "suspicious_stew",
            "ominous_bottle", "shield", "decorated_pot");
    private static final Map<String, Recipe> indexed = new HashMap<>();
    private static List<Recipe> visible = List.of();
    private static Map<String, ItemStack> ingredients = Map.of();
    private static Map<IRecipeType<Recipe>, ItemStack> stationIcons = Map.of();
    private static IJeiRuntime runtime;
    private static Set<String> removedVanilla = Set.of();
    private static Set<String> replacedItems = Set.of();
    private static final List<Runnable> restoreVanilla = new ArrayList<>();

    @Override public Identifier getPluginUid() { return ID; }

    @Override public void registerItemSubtypes(ISubtypeRegistration registration) {
        if (!FoundationRecipes.available()) return;
        for (var item : BuiltInRegistries.ITEM) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (id.getNamespace().equals("minecraft") && !JEI_SUBTYPES.contains(id.getPath())) {
                boolean gear = GEAR.matcher(id.getPath()).matches();
                registration.registerSubtypeInterpreter(item, (stack, context) -> {
                    var foundation = foundationId(stack);
                    // JEI treats an absent subtype as a wildcard when hiding ingredients.
                    if (foundation == null && gear && context == UidContext.Ingredient) return "minecraft:vanilla_gear";
                    return foundation;
                });
            }
        }
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        if (!FoundationRecipes.available()) return;
        var gui = registration.getJeiHelpers().getGuiHelper();
        for (var entry : CATEGORIES.entrySet()) {
            var fallbackIcon = switch (entry.getKey()) {
                case "crafting_table" -> Items.CRAFTING_TABLE;
                case "brewing_stand" -> Items.BREWING_STAND;
                case DROPS -> Items.BONE;
                default -> Items.AMETHYST_SHARD;
            };
            registration.addRecipeCategories(new Workshop(entry.getValue(), gui,
                    gui.createDrawableItemLike(fallbackIcon), gui.createAnimatedRecipeArrow(40)));
        }
    }

    @Override public void registerAdvanced(IAdvancedRegistration registration) {
        if (!FoundationRecipes.available()) return;
        CATEGORIES.values().forEach(category -> registerGearShortcut(registration, category.type()));
    }

    private static void registerGearShortcut(IAdvancedRegistration registration, IRecipeType<Recipe> type) {
        registration.addSimpleRecipeManagerPlugin(type, new ISimpleRecipeManagerPlugin<>() {
            @Override public boolean isHandledInput(ITypedIngredient<?> ingredient) { return false; }
            @Override public boolean isHandledOutput(ITypedIngredient<?> ingredient) { return !getRecipesForOutput(ingredient).isEmpty(); }
            @Override public List<Recipe> getRecipesForInput(ITypedIngredient<?> ingredient) { return List.of(); }

            // The untagged gear in the vanilla sidebar is a shortcut to its seasonal recipes.
            @Override public List<Recipe> getRecipesForOutput(ITypedIngredient<?> ingredient) {
                var stack = ingredient.getItemStack().orElse(ItemStack.EMPTY);
                if (stack.isEmpty() || foundationId(stack) != null) return List.of();
                var material = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                if (!replacedItems.contains(material)) return List.of();
                return visible.stream().filter(recipe -> material.equals(recipe.vanillaShortcut()) && typeFor(recipe).equals(type))
                        .toList();
            }
            @Override public List<Recipe> getAllRecipes() { return List.of(); }
        });
    }

    @Override public void onRuntimeAvailable(IJeiRuntime available) {
        if (!FoundationRecipes.available()) return;
        runtime = available;
        syncVanilla(FoundationRecipes.removedVanilla(), FoundationRecipes.replacedItems());
        sync(FoundationRecipes.recipes());
    }

    @Override public void onRuntimeUnavailable() {
        runtime = null;
        indexed.clear();
        visible = List.of();
        ingredients = Map.of();
        stationIcons = Map.of();
        removedVanilla = Set.of();
        replacedItems = Set.of();
        restoreVanilla.clear();
    }

    static void syncVanilla(Set<String> removed, Set<String> replaced) {
        if (runtime == null || (removedVanilla.equals(removed) && replacedItems.equals(replaced))) return;
        restoreVanilla.forEach(Runnable::run);
        restoreVanilla.clear();
        removedVanilla = removed;
        replacedItems = replaced;
        hideVanilla(RecipeTypes.CRAFTING);
        hideVanilla(RecipeTypes.STONECUTTING);
        hideVanilla(RecipeTypes.SMITHING);
        hideVanilla(RecipeTypes.SMELTING);
        hideVanilla(RecipeTypes.BLASTING);
        hideVanilla(RecipeTypes.SMOKING);
        hideVanilla(RecipeTypes.CAMPFIRE_COOKING);
        hideLegacyEquipmentOutputs(RecipeTypes.ANVIL, mezz.jei.api.recipe.vanilla.IJeiAnvilRecipe::getOutputs);
        hideLegacyEquipmentOutputs(RecipeTypes.GRINDSTONE, mezz.jei.api.recipe.vanilla.IJeiGrindstoneRecipe::getOutputs);
        int categories = restoreVanilla.size();
        int hiddenItems = hideReplacedItems();
        org.slf4j.LoggerFactory.getLogger("MoonStrix JEI").info(
                "FOUNDATION_JEI_VANILLA_FILTER removed={} categories={} hiddenItems={}",
                removedVanilla.size(), categories, hiddenItems);
    }

    private static <R extends net.minecraft.world.item.crafting.Recipe<?>> void hideVanilla(IRecipeHolderType<R> type) {
        if (removedVanilla.isEmpty()) return;
        var manager = runtime.getRecipeManager();
        var denied = manager.createRecipeLookup(type).get()
                .filter(recipe -> removedVanilla.contains(recipe.id().identifier().toString())).toList();
        if (denied.isEmpty()) return;
        manager.hideRecipes(type, denied);
        restoreVanilla.add(() -> manager.unhideRecipes(type, denied));
    }

    private static <R> void hideLegacyEquipmentOutputs(IRecipeType<R> type, Function<R, List<ItemStack>> outputs) {
        if (replacedItems.isEmpty()) return;
        var manager = runtime.getRecipeManager();
        var denied = manager.createRecipeLookup(type).get()
                .filter(recipe -> outputs.apply(recipe).stream().anyMatch(FoundationRecipePlugin::isReplacedVanillaItem)).toList();
        if (denied.isEmpty()) return;
        manager.hideRecipes(type, denied);
        restoreVanilla.add(() -> manager.unhideRecipes(type, denied));
    }

    private static boolean isReplacedVanillaItem(ItemStack item) {
        return foundationId(item) == null && replacedItems.contains(BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
    }

    private static int hideReplacedItems() {
        if (replacedItems.isEmpty()) return 0;
        var visibility = runtime.getJeiHelpers().getIngredientVisibility();
        var type = VanillaTypes.ITEM_STACK;
        var context = List.of(UidContext.Ingredient);
        var items = runtime.getIngredientManager().getAllIngredients(type).stream()
                .filter(FoundationRecipePlugin::isReplacedVanillaItem)
                .filter(item -> visibility.isIngredientVisible(type, item, UidContext.Ingredient))
                .toList();
        if (items.isEmpty()) return 0;
        visibility.hideIngredients(type, items, context);
        restoreVanilla.add(() -> visibility.unhideIngredients(type, items, context));
        return items.size();
    }

    static void sync(List<Recipe> recipes) {
        if (runtime == null || (recipes.isEmpty() && visible.isEmpty())) return;
        var manager = runtime.getRecipeManager();
        var requested = new ArrayList<Recipe>(recipes.size());
        var newRows = new ArrayList<Recipe>();
        for (Recipe recipe : recipes) {
            var existing = indexed.get(recipe.id());
            if (existing == null || !sameRecipe(existing, recipe)) {
                indexed.put(recipe.id(), recipe);
                newRows.add(recipe);
                existing = recipe;
            }
            requested.add(existing);
        }
        var hidden = visible.stream().filter(recipe -> !requested.contains(recipe)).toList();
        group(hidden).forEach(manager::hideRecipes);

        var itemManager = runtime.getIngredientManager();
        var nextItems = new LinkedHashMap<String, ItemStack>();
        for (Recipe recipe : requested) {
            Stream.concat(recipe.inputs().stream(), recipe.outputs().stream())
                    .filter(stack -> !stack.isEmpty()).forEach(stack -> {
                        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                        var model = foundationId(stack);
                        if (model != null && id.getNamespace().equals("minecraft") && !JEI_SUBTYPES.contains(id.getPath()))
                            nextItems.putIfAbsent(id + "/" + model, stack.copyWithCount(1));
                    });
        }
        var removedItems = ingredients.entrySet().stream().filter(entry -> !nextItems.containsKey(entry.getKey()))
                .map(Map.Entry::getValue).toList();
        var addedItems = nextItems.entrySet().stream().filter(entry -> !ingredients.containsKey(entry.getKey()))
                .map(Map.Entry::getValue).toList();
        if (!removedItems.isEmpty()) itemManager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, removedItems);
        if (!addedItems.isEmpty()) itemManager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, addedItems);
        var grouped = group(requested);
        var icons = new LinkedHashMap<IRecipeType<Recipe>, ItemStack>();
        grouped.forEach((type, rows) -> {
            var first = rows.getFirst();
            if (first.drop() == null && !first.stationIcon().isEmpty()) icons.put(type, first.stationIcon());
        });
        stationIcons = Map.copyOf(icons);
        group(newRows).forEach(manager::addRecipes);
        grouped.forEach(manager::unhideRecipes);
        ingredients = Map.copyOf(nextItems);
        visible = List.copyOf(requested);
        org.slf4j.LoggerFactory.getLogger("MoonStrix JEI").info(
                "FOUNDATION_JEI_INDEXED recipes={} items={} categories={} mobDrops={}",
                visible.size(), ingredients.size(), grouped.size(), visible.stream().filter(row -> row.drop() != null).count());
    }

    static int open() {
        if (runtime == null || FoundationRecipes.recipes().isEmpty()) {
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.displayClientMessage(
                    Component.literal("Сервер ещё не прислал доступные рецепты Foundation"), false);
            return 0;
        }
        runtime.getRecipesGui().showTypes(new ArrayList<>(group(visible).keySet()));
        return 1;
    }

    private record Category(IRecipeType<Recipe> type, Component title) {}

    private static Map<String, Category> categories() {
        var names = new Properties();
        try (var file = new InputStreamReader(Objects.requireNonNull(FoundationRecipePlugin.class
                .getResourceAsStream("/moonstrix-jei-categories.properties")), StandardCharsets.UTF_8)) {
            names.load(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var categories = new LinkedHashMap<String, Category>();
        categories.put(FALLBACK, new Category(IRecipeType.create(ID, Recipe.class), Component.literal("Станции Foundation")));
        names.stringPropertyNames().stream().sorted().forEach(key -> categories.put(key, new Category(
                IRecipeType.create(Identifier.fromNamespaceAndPath("moonstrix", key.equals(DROPS) ? key : "station/" + key),
                        Recipe.class), Component.literal(names.getProperty(key)))));
        return java.util.Collections.unmodifiableMap(categories);
    }

    private static IRecipeType<Recipe> typeFor(Recipe recipe) {
        return CATEGORIES.getOrDefault(recipe.category(), CATEGORIES.get(FALLBACK)).type();
    }

    private static Map<IRecipeType<Recipe>, List<Recipe>> group(List<Recipe> recipes) {
        var groups = new LinkedHashMap<IRecipeType<Recipe>, List<Recipe>>();
        for (var recipe : recipes) groups.computeIfAbsent(typeFor(recipe), ignored -> new ArrayList<>()).add(recipe);
        return groups;
    }

    private static String foundationId(ItemStack stack) {
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (model != null && model.getNamespace().equals("moonstrix")) return model.toString();
        var data = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        if (data == null) return null;
        return data.strings().stream().filter(value -> value.startsWith("moonstrix:")).findFirst().orElse(null);
    }

    private static boolean sameRecipe(Recipe first, Recipe second) {
        return first.milliAm() == second.milliAm() && first.ticks() == second.ticks()
                && first.gate().equals(second.gate()) && first.station().equals(second.station())
                && first.category().equals(second.category()) && Objects.equals(first.drop(), second.drop())
                && Objects.equals(first.vanillaShortcut(), second.vanillaShortcut())
                && ItemStack.matches(first.stationIcon(), second.stationIcon())
                && ItemStack.listMatches(first.inputs(), second.inputs()) && ItemStack.listMatches(first.outputs(), second.outputs());
    }

    private record Workshop(Category category, IGuiHelper gui, IDrawable icon, IDrawable arrow) implements IRecipeCategory<Recipe> {
        private static final int SLOT = 18;
        private static final int FLOW_CENTER = 51;

        @Override public IRecipeType<Recipe> getRecipeType() { return category.type(); }
        @Override public Component getTitle() { return category.title(); }
        @Override public int getWidth() { return 164; }
        @Override public int getHeight() { return 88; }
        @Override public IDrawable getIcon() {
            var station = stationIcons.get(category.type());
            return station == null ? icon : gui.createDrawableItemStack(station);
        }
        @Override public Identifier getIdentifier(Recipe recipe) {
            return Identifier.fromNamespaceAndPath("moonstrix", recipe.drop() == null ? "workshop/" + recipe.id() : recipe.id());
        }

        @Override public void setRecipe(IRecipeLayoutBuilder layout, Recipe recipe, IFocusGroup focuses) {
            if (recipe.drop() != null) {
                layout.addSlot(RecipeIngredientRole.RENDER_ONLY, 19, 41).setStandardSlotBackground().add(recipe.stationIcon());
                layout.addOutputSlot(127, 41).setOutputSlotBackground().add(recipe.outputs().getFirst());
                return;
            }
            layout.addSlot(RecipeIngredientRole.CRAFTING_STATION, 5, 4).setStandardSlotBackground()
                    .add(recipe.stationIcon());
            grid(layout, recipe.inputs(), 40, 4, false);
            grid(layout, recipe.outputs(), 135, 3, true);
        }

        private static void grid(IRecipeLayoutBuilder layout, List<ItemStack> items, int center, int columns,
                                 boolean output) {
            int rows = (items.size() + columns - 1) / columns;
            int top = FLOW_CENTER - rows * SLOT / 2 + 1;
            for (int i = 0; i < items.size(); i++) {
                int row = i / columns;
                int rowSize = Math.min(columns, items.size() - row * columns);
                int x = center - rowSize * SLOT / 2 + (i % columns) * SLOT + 1;
                int y = top + row * SLOT;
                if (output && items.size() == 1) layout.addOutputSlot(x, y).setOutputSlotBackground().add(items.get(i));
                else if (output) layout.addOutputSlot(x, y).setStandardSlotBackground().add(items.get(i));
                else layout.addInputSlot(x, y).setStandardSlotBackground().add(items.get(i));
            }
        }

        @Override public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphics graphics, double mouseX, double mouseY) {
            var font = Minecraft.getInstance().font;
            if (recipe.drop() != null) {
                arrow.draw(graphics, 71, 49 - arrow.getHeight() / 2);
                graphics.drawString(font, Component.translatable("entity.minecraft." + recipe.drop().mob()), 7, 8,
                        0xff3f3543, false);
                int y = 66;
                for (var line : font.split(Component.literal(recipe.drop().requirements()), 150)) {
                    graphics.drawString(font, line, 7, y, 0xff57515a, false);
                    y += 10;
                }
                return;
            }
            boolean workbenchInstruction = recipe.category().equals("crafting_table") && recipe.station().contains(" · ");
            Component heading = workbenchInstruction || category.type().equals(CATEGORIES.get(FALLBACK).type())
                    ? Component.literal(recipe.station()) : recipe.outputs().getFirst().getHoverName();
            var headingLines = font.split(heading, 131);
            for (int line = 0; line < Math.min(2, headingLines.size()); line++) {
                graphics.drawString(font, headingLines.get(line), 27, (headingLines.size() == 1 ? 8 : 4) + line * 10,
                        0xff3f3543, false);
            }
            arrow.draw(graphics, 82, FLOW_CENTER - arrow.getHeight() / 2);
            String duration = BigDecimal.valueOf(recipe.ticks()).divide(BigDecimal.valueOf(20)).stripTrailingZeros().toPlainString();
            String mana = BigDecimal.valueOf(recipe.milliAm(), 3).stripTrailingZeros().toPlainString();
            String era = switch (recipe.gate()) {
                case "START_1" -> "Начало I";
                case "START_2" -> "Начало II";
                case "NETHER" -> "Незер";
                case "END" -> "Энд";
                default -> "Фронтир";
            };
            String info = era + (recipe.milliAm() > 0 ? "  ·  " + mana + " АМ" : "")
                    + (recipe.ticks() > 0 ? "  ·  " + duration + " с" : "");
            graphics.drawString(font, info, 5, 77, 0xff57515a, false);
        }
    }
}
