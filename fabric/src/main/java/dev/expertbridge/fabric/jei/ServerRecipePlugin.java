package dev.expertbridge.fabric.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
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
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IModIngredientRegistration;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import dev.expertbridge.client.ClientUiPreferences;
import dev.expertbridge.fabric.jei.ServerRecipes.Recipe;
import dev.expertbridge.fabric.jei.ServerRecipes.Category;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

public final class ServerRecipePlugin implements IModPlugin {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("expertbridge", "catalog");
    // JEI adds recipes at runtime but registers category objects only at startup.
    static final int SLOTS = 64;
    private static final List<IRecipeType<Recipe>> TYPES = java.util.stream.IntStream.range(0, SLOTS)
            .mapToObj(index -> IRecipeType.create(Identifier.fromNamespaceAndPath("expertbridge", "catalog/" + index),
                    Recipe.class)).toList();
    private static List<Category> categories = List.of();
    private static Map<Identifier, Recipe> visible = Map.of();
    private static Map<Identifier, CatalogIngredient> ingredients = Map.of();
    private static Map<Item, List<CatalogIngredient>> variants = Map.of();
    private static Map<String, CatalogIngredient> byIdentity = Map.of();
    private static Map<IRecipeType<Recipe>, List<Recipe>> rows = Map.of();
    private static IJeiRuntime runtime;
    private static Set<String> removedVanilla = Set.of();
    private static Set<String> replacedItems = Set.of();
    private static final List<Runnable> restoreVanilla = new ArrayList<>();

    @Override public Identifier getPluginUid() { return ID; }

    @Override public void registerIngredients(IModIngredientRegistration registration) {
        if (ServerRecipes.available()) CatalogIngredient.register(registration);
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        if (!ServerRecipes.available()) return;
        var gui = registration.getJeiHelpers().getGuiHelper();
        for (int i = 0; i < SLOTS; i++)
            registration.addRecipeCategories(new Workshop(i, gui, gui.createAnimatedRecipeArrow(40)));
    }

    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        if (!ServerRecipes.available()) return;
        // Let JEI focus the same typed variant as the sidebar when hovering an inventory
        // slot. Vanilla slots, other mods' items and servers without a catalog pass through.
        registration.addGenericGuiContainerHandler(AbstractContainerScreen.class,
                new IGuiContainerHandler<AbstractContainerScreen<?>>() {
            @Override public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(
                    IClickableIngredientFactory factory, AbstractContainerScreen<?> screen, double x, double y) {
                if (runtime == null || variants.isEmpty()) return Optional.empty();
                var bounds = runtime.getScreenHelper().getGuiProperties(screen).orElse(null);
                if (bounds == null) return Optional.empty();
                for (var slot : screen.getMenu().slots) {
                    int left = bounds.guiLeft() + slot.x;
                    int top = bounds.guiTop() + slot.y;
                    if (x < left - 1 || x >= left + 17 || y < top - 1 || y >= top + 17
                            || !slot.isActive() || !slot.hasItem()) continue;
                    var stack = slot.getItem();
                    var entry = variant(stack);
                    if (entry != null) return factory.createBuilder(CatalogIngredient.TYPE, entry)
                            .buildWithArea(left, top, 16, 16);
                    break;
                }
                return Optional.empty();
            }
        });
    }

    @Override public void registerAdvanced(IAdvancedRegistration registration) {
        if (!ServerRecipes.available()) return;
        for (int slot = 0; slot < SLOTS; slot++) registerLookup(registration, slot);
    }

    private static void registerLookup(IAdvancedRegistration registration, int index) {
        registration.addSimpleRecipeManagerPlugin(TYPES.get(index), new ISimpleRecipeManagerPlugin<>() {
            @Override public boolean isHandledInput(ITypedIngredient<?> ingredient) { return !getRecipesForInput(ingredient).isEmpty(); }
            @Override public boolean isHandledOutput(ITypedIngredient<?> ingredient) { return !getRecipesForOutput(ingredient).isEmpty(); }
            @Override public List<Recipe> getRecipesForInput(ITypedIngredient<?> ingredient) { return find(ingredient, false); }
            @Override public List<Recipe> getRecipesForOutput(ITypedIngredient<?> ingredient) { return find(ingredient, true); }
            @Override public List<Recipe> getAllRecipes() { return rows.getOrDefault(TYPES.get(index), List.of()); }

            private List<Recipe> find(ITypedIngredient<?> ingredient, boolean output) {
                var candidates = getAllRecipes();
                if (candidates.isEmpty() || runtime == null) return List.of();
                var typed = ingredient.getIngredient(CatalogIngredient.TYPE);
                var stack = ingredient.getItemStack().orElse(ItemStack.EMPTY);
                if (typed.isPresent()) {
                    var key = typed.get().key();
                    return candidates.stream().filter(recipe -> (output ? recipe.outputs() : recipe.inputs()).stream()
                            .anyMatch(part -> part.custom() && part.key().equals(key))).toList();
                }
                if (stack.isEmpty()) return List.of();
                boolean custom = isVariant(stack);
                String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                boolean shortcut = output && !custom && replacedItems.contains(item);
                var helper = runtime.getIngredientManager().getIngredientHelper(VanillaTypes.ITEM_STACK);
                var uid = custom ? null : helper.getUid(stack, UidContext.Recipe);
                return candidates.stream().filter(recipe -> (shortcut && item.equals(recipe.card().shortcut()))
                        || (output ? recipe.outputs() : recipe.inputs()).stream().anyMatch(part -> custom
                                ? part.matches(stack) : !part.custom() && part.stack().is(stack.getItem())
                                && helper.getUid(part.stack(), UidContext.Recipe).equals(uid))).toList();
            }
        });
    }

    static boolean focusSlot(AbstractContainerScreen<?> screen, double x, double y,
                             com.mojang.blaze3d.platform.InputConstants.Key key) {
        if (runtime == null || variants.isEmpty()) return false;
        var keys = runtime.getKeyMappings();
        var role = keys.getShowRecipe().isActiveAndMatches(key) ? RecipeIngredientRole.OUTPUT
                : keys.getShowUses().isActiveAndMatches(key) ? RecipeIngredientRole.INPUT : null;
        if (role == null) return false;
        var bounds = runtime.getScreenHelper().getGuiProperties(screen).orElse(null);
        if (bounds == null) return false;
        for (var slot : screen.getMenu().slots) {
            int left = bounds.guiLeft() + slot.x;
            int top = bounds.guiTop() + slot.y;
            if (x < left - 1 || x >= left + 17 || y < top - 1 || y >= top + 17
                    || !slot.isActive() || !slot.hasItem()) continue;
            var stack = slot.getItem();
            var item = variant(stack);
            if (item != null) {
                runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory()
                        .createFocus(role, CatalogIngredient.TYPE, item));
                return true;
            }
            break;
        }
        return false;
    }

    private static boolean isVariant(ItemStack stack) {
        return variant(stack) != null;
    }

    private static CatalogIngredient variant(ItemStack stack) {
        var options = variants.get(stack.getItem());
        if (options == null && !dev.expertbridge.fabric.NativeCatalog.registered(stack.getItem())) return null;
        String id = dev.expertbridge.fabric.NativeCatalog.identityOf(stack);
        if (id != null) {
            var entry = byIdentity.get(id);
            if (entry != null && (entry.stack().is(stack.getItem()) || entry.display().is(stack.getItem()))) return entry;
        }
        if (options != null) for (var entry : options)
            if (entry.identity() == null && entry.matches(stack)) return entry;
        return null;
    }

    @Override public void onRuntimeAvailable(IJeiRuntime available) {
        if (!ServerRecipes.available()) return;
        runtime = available;
        // Local registry entries are presentation aliases. Only the server's
        // knowledge-filtered catalog should populate the JEI sidebar.
        var nativeItems = runtime.getIngredientManager().getAllIngredients(VanillaTypes.ITEM_STACK).stream()
                .filter(stack -> dev.expertbridge.fabric.NativeCatalog.registered(stack.getItem())).toList();
        if (!nativeItems.isEmpty()) runtime.getJeiHelpers().getIngredientVisibility()
                .hideIngredients(VanillaTypes.ITEM_STACK, nativeItems, List.of(UidContext.Ingredient));
        ServerRecipes.sync();
    }

    @Override public void onRuntimeUnavailable() {
        runtime = null;
        visible = Map.of();
        rows = Map.of();
        variants = Map.of();
        byIdentity = Map.of();
        categories = List.of();
        ingredients = Map.of();
        removedVanilla = Set.of();
        replacedItems = Set.of();
        restoreVanilla.clear();
    }

    private static void syncVanilla(Set<String> removed, Set<String> replaced) {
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
        org.slf4j.LoggerFactory.getLogger("ExpertBridge JEI").info(
                "Vanilla filter removed={} categories={} hiddenItems={}",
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
                .filter(recipe -> outputs.apply(recipe).stream().anyMatch(ServerRecipePlugin::isReplacedVanillaItem)).toList();
        if (denied.isEmpty()) return;
        manager.hideRecipes(type, denied);
        restoreVanilla.add(() -> manager.unhideRecipes(type, denied));
    }

    private static boolean isReplacedVanillaItem(ItemStack item) {
        return replacedItems.contains(BuiltInRegistries.ITEM.getKey(item.getItem()).toString())
                && !isVariant(item);
    }

    private static int hideReplacedItems() {
        if (replacedItems.isEmpty()) return 0;
        var visibility = runtime.getJeiHelpers().getIngredientVisibility();
        var type = VanillaTypes.ITEM_STACK;
        var context = List.of(UidContext.Ingredient);
        var items = runtime.getIngredientManager().getAllIngredients(type).stream()
                .filter(ServerRecipePlugin::isReplacedVanillaItem)
                .filter(item -> visibility.isIngredientVisible(type, item, UidContext.Ingredient))
                .toList();
        if (items.isEmpty()) return 0;
        visibility.hideIngredients(type, items, context);
        restoreVanilla.add(() -> visibility.unhideIngredients(type, items, context));
        return items.size();
    }

    static void sync(List<Category> sections, List<Recipe> recipes, Set<String> removed, Set<String> replaced) {
        if (runtime == null) return;
        var manager = runtime.getRecipeManager();
        var next = slots(sections);
        var requested = new LinkedHashMap<Identifier, Recipe>();
        var nextItems = new LinkedHashMap<Identifier, CatalogIngredient>();
        for (var recipe : recipes) {
            requested.put(recipe.id(), recipe);
            Stream.concat(recipe.inputs().stream(), recipe.outputs().stream())
                    .filter(item -> item.custom()).forEach(item -> nextItems.putIfAbsent(item.key(), item.count(1)));
        }
        var itemManager = runtime.getIngredientManager();
        var obsolete = ingredients.entrySet().stream().filter(entry -> !nextItems.containsKey(entry.getKey()))
                .map(Map.Entry::getValue).toList();
        var added = nextItems.entrySet().stream().filter(entry -> !ingredients.containsKey(entry.getKey()))
                .map(Map.Entry::getValue).toList();
        if (!obsolete.isEmpty()) itemManager.removeIngredientsAtRuntime(CatalogIngredient.TYPE, obsolete);
        if (!added.isEmpty()) itemManager.addIngredientsAtRuntime(CatalogIngredient.TYPE, added);
        ingredients = Map.copyOf(nextItems);
        categories = List.copyOf(sections);
        visible = requested;
        byIdentity = new java.util.HashMap<>();
        for (var entry : ingredients.values()) if (entry.identity() != null) byIdentity.put(entry.identity(), entry);
        variants = ingredients.values().stream().collect(java.util.stream.Collectors.groupingBy(item -> item.stack().getItem()));
        // Use the plugin for every query. A second index via addRecipes would also match
        // ordinary ingredients by carrier, merging unrelated model variants in inventory R/U.
        rows = group(recipes, next);
        syncVanilla(removed, replaced);
        for (var type : TYPES) {
            if (rows.containsKey(type)) manager.unhideRecipeCategory(type);
            else manager.hideRecipeCategory(type);
        }
        org.slf4j.LoggerFactory.getLogger("ExpertBridge JEI").info("Indexed {} recipes, {} ingredients, {} categories",
                visible.size(), ingredients.size(), rows.size());
    }

    static void open(String provider) {
        if (runtime == null || visible.isEmpty()) return;
        var slots = slots(categories);
        var types = visible.values().stream().filter(recipe -> recipe.id().getNamespace().equals(provider))
                .map(recipe -> slots.get(recipe.category())).distinct().toList();
        if (!types.isEmpty()) runtime.getRecipesGui().showTypes(new ArrayList<>(types));
    }

    private static Map<Identifier, IRecipeType<Recipe>> slots(List<Category> sections) {
        var indices = new LinkedHashMap<Identifier, IRecipeType<Recipe>>();
        for (int i = 0; i < sections.size(); i++) indices.put(sections.get(i).id(), TYPES.get(i));
        return indices;
    }

    private static Map<IRecipeType<Recipe>, List<Recipe>> group(List<Recipe> recipes, Map<Identifier, IRecipeType<Recipe>> slots) {
        var groups = new LinkedHashMap<IRecipeType<Recipe>, List<Recipe>>();
        for (var recipe : recipes) groups.computeIfAbsent(slots.get(recipe.category()), ignored -> new ArrayList<>()).add(recipe);
        return groups;
    }

    private record Workshop(int slot, IGuiHelper gui, IDrawable arrow) implements IRecipeCategory<Recipe> {
        private static final int SLOT = 18;
        private static final int FLOW_CENTER = 52;
        private static final int INK = 0xff372a44;
        private static final int MUTED = 0xff55475f;
        private static final int ACCENT = 0xff764da1;

        @Override public IRecipeType<Recipe> getRecipeType() { return TYPES.get(slot); }
        @Override public Component getTitle() {
            return slot < categories.size() ? categories.get(slot).title() : Component.empty();
        }
        @Override public int getWidth() { return 164; }
        @Override public int getHeight() { return 102; }
        @Override public IDrawable getIcon() {
            return slot < categories.size() ? gui.createDrawableItemStack(categories.get(slot).icon()) : null;
        }
        @Override public Identifier getIdentifier(Recipe recipe) { return recipe.id(); }

        @Override public void setRecipe(IRecipeLayoutBuilder layout, Recipe recipe, IFocusGroup focuses) {
            if (recipe.card().source() != null) {
                layout.addSlot(RecipeIngredientRole.RENDER_ONLY, 19, 44).setStandardSlotBackground().add(recipe.stationIcon());
                recipe.outputs().getFirst().add(layout.addOutputSlot(127, 44).setOutputSlotBackground());
                return;
            }
            layout.addSlot(RecipeIngredientRole.CRAFTING_STATION, 5, 4).setStandardSlotBackground()
                    .add(recipe.stationIcon());
            if (recipe.card().grid() != null) {
                for (int i = 0; i < 9; i++) {
                    int input = recipe.card().grid().get(i);
                    if (input < 0 || input >= recipe.inputs().size()) continue;
                    recipe.inputs().get(input).count(1).add(layout.addInputSlot(14 + i % 3 * SLOT, 26 + i / 3 * SLOT));
                }
            } else {
                grid(layout, recipe.inputs(), 40, recipe.inputs().size() > 9 ? 4 : 3, false);
            }
            grid(layout, recipe.outputs(), 135, 3, true);
        }

        private static void grid(IRecipeLayoutBuilder layout, List<CatalogIngredient> items, int center, int columns,
                                 boolean output) {
            int rows = (items.size() + columns - 1) / columns;
            int top = FLOW_CENTER - rows * SLOT / 2 + 1;
            for (int i = 0; i < items.size(); i++) {
                int row = i / columns;
                int rowSize = Math.min(columns, items.size() - row * columns);
                int x = center - rowSize * SLOT / 2 + (i % columns) * SLOT + 1;
                int y = top + row * SLOT;
                if (output && items.size() == 1) items.get(i).add(layout.addOutputSlot(x, y).setOutputSlotBackground());
                else if (output) items.get(i).add(layout.addOutputSlot(x, y).setStandardSlotBackground());
                else items.get(i).add(layout.addInputSlot(x, y).setStandardSlotBackground());
            }
        }

        @Override public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphics graphics, double mouseX, double mouseY) {
            var font = Minecraft.getInstance().font;
            if (recipe.card().source() != null) {
                drawFlow(graphics);
                graphics.drawString(font, Component.translatableWithFallback(recipe.card().source().translationKey(), recipe.card().source().label()), 7, 8,
                        INK, false);
                int y = 67;
                for (var line : font.split(Component.literal(recipe.card().source().description()), 150)) {
                    if (y > 90) break;
                    graphics.drawString(font, line, 7, y, MUTED, false);
                    y += 10;
                }
                return;
            }
            var hints = recipe.card().hints();
            if (hints != null) {
                graphics.drawString(font, hints.get(0), 27, 4, INK, false);
                graphics.drawString(font, hints.get(1), 27, 15, ACCENT, false);
                graphics.drawString(font, hints.get(2), 5, 28, MUTED, false);
                graphics.drawString(font, hints.get(3), 5, 70, INK, false);
            } else {
                Component heading = recipe.card().heading() == null ? recipe.outputs().getFirst().stack().getHoverName()
                        : Component.literal(recipe.card().heading());
                var headingLines = font.split(heading, 131);
                for (int line = 0; line < Math.min(2, headingLines.size()); line++) {
                    graphics.drawString(font, headingLines.get(line), 27, (headingLines.size() == 1 ? 8 : 4) + line * 10,
                            INK, false);
                }
            }
            if (recipe.card().grid() != null) {
                for (int cell = 0; cell < 9; cell++) {
                    gui.getSlotDrawable().draw(graphics, 13 + cell % 3 * SLOT, 25 + cell / 3 * SLOT);
                }
            }
            drawFlow(graphics);
            String info = recipe.card().footer();
            if (info == null || info.isEmpty()) return;
            graphics.fill(5, 83, 159, 84, 0x60764da1);
            graphics.drawString(font, info, 5, 89, MUTED, false);
        }

        private void drawFlow(GuiGraphics graphics) {
            int x = 89 - arrow.getWidth() / 2;
            int y = FLOW_CENTER - arrow.getHeight() / 2;
            if (ClientUiPreferences.reducedMotion()) {
                graphics.drawString(Minecraft.getInstance().font, "→", 85, FLOW_CENTER - 4, ACCENT, false);
                return;
            }
            arrow.draw(graphics, x, y);
            int point = 77 + (int) (System.nanoTime() / 55_000_000L % 24);
            graphics.fill(point - 2, FLOW_CENTER + 11, point + 2, FLOW_CENTER + 12, 0x66764da1);
            graphics.fill(point, FLOW_CENTER + 10, point + 1, FLOW_CENTER + 13, ACCENT);
        }
    }
}
