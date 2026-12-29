package dev.expertbridge.fabric;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.server.packs.resources.ResourceManager;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Local, explicitly installed definitions. Never mutate the frozen registries on join. */
public final class NativeCatalog {
    private NativeCatalog() {}
    private record Entry(Item carrier, Item item, Identifier model) {}
    private static final Map<String, Entry> entries = new HashMap<>();
    private static final Map<Item, String> identities = new java.util.IdentityHashMap<>();

    static void register() {
        var path = FabricLoader.getInstance().getConfigDir().resolve("expertbridge/native-catalog.tsv");
        if (!Files.isRegularFile(path)) return;
        try {
            if (Files.size(path) > 256 * 1024) throw new IOException("Catalog too large");
            var rows = Files.readAllLines(path);
            if (rows.size() > 2048) throw new IOException("Too many definitions");
            for (var row : rows) {
                var fields = row.split("\t", -1);
                if (fields.length != 4) continue;
                if (fields[0].equals("@mob")) {
                    registerMob(fields[1], fields[2], fields[3]);
                    continue;
                }
                var id = Identifier.tryParse(fields[0]);
                var carrierId = Identifier.tryParse(fields[1]);
                var blockId = fields[2].equals("-") ? null : Identifier.tryParse(fields[2]);
                if (blockId == null && !fields[2].equals("-")) continue;
                if (id == null || id.getNamespace().equals("minecraft") || carrierId == null
                        || !carrierId.getNamespace().equals("minecraft") || BuiltInRegistries.ITEM.containsKey(id)
                        || !BuiltInRegistries.ITEM.containsKey(carrierId)) continue;
                var carrier = BuiltInRegistries.ITEM.getValue(carrierId);
                var props = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id));
                var model = fields[3].equals("-") ? null : Identifier.tryParse(fields[3]);
                if (model != null) props.component(net.minecraft.core.component.DataComponents.ITEM_MODEL, model);
                Item item;
                if (blockId == null) {
                    item = new Item(props);
                } else {
                    if (blockId.getNamespace().equals("minecraft") || BuiltInRegistries.BLOCK.containsKey(blockId)
                            || !(carrier instanceof BlockItem original)) continue;
                    var state = BlockBehaviour.Properties.ofFullCopy(original.getBlock())
                            .setId(ResourceKey.create(Registries.BLOCK, blockId));
                    var block = Registry.register(BuiltInRegistries.BLOCK, blockId, new Block(state));
                    item = new BlockItem(block, props);
                }
                entries.put(fields[0], new Entry(carrier, Registry.register(BuiltInRegistries.ITEM, id, item), model));
                identities.put(item, fields[0]);
                if (model != null && item instanceof BlockItem block)
                    dev.expertbridge.client.ClientBlockModels.registerNativeBlock(model, block);
            }
            org.slf4j.LoggerFactory.getLogger("ExpertBridge").info("Registered {} local content IDs", entries.size());
        } catch (IOException invalid) {
            org.slf4j.LoggerFactory.getLogger("ExpertBridge").warn("Could not read the local catalog", invalid);
        }
    }

    private static void registerMob(String id, String carrierId, String asset) {
        var key = Identifier.tryParse(id);
        var base = Identifier.tryParse(carrierId);
        if (key == null || key.getNamespace().equals("minecraft") || base == null
                || !base.getNamespace().equals("minecraft") || Identifier.tryParse(asset) == null
                || asset.length() > 128 || !BuiltInRegistries.ENTITY_TYPE.containsKey(base)) return;
        var carrier = BuiltInRegistries.ENTITY_TYPE.getValue(base);
        if (carrier == net.minecraft.world.entity.EntityType.PLAYER) return;
        var alias = BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElse(null);
        if (alias == null) {
            var size = carrier.getDimensions();
            var builder = net.minecraft.world.entity.EntityType.Builder.createNothing(carrier.getCategory())
                    .sized(size.width(), size.height()).eyeHeight(size.eyeHeight())
                    .clientTrackingRange(carrier.clientTrackingRange()).updateInterval(carrier.updateInterval())
                    .noSave().noSummon();
            alias = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                    builder.build(ResourceKey.create(Registries.ENTITY_TYPE, key)));
        } else if (dev.expertbridge.client.ClientMobTypes.carrier(alias) != carrier) return;
        dev.expertbridge.client.ClientMobTypes.register(new dev.expertbridge.api.ActionId(asset), carrier, alias);
    }

    static void registerModelResolvers() {
        if (entries.isEmpty()) return;
        PreparableModelLoadingPlugin.register(
                (state, executor) -> CompletableFuture.supplyAsync(() -> blockModels(state.resourceManager()), executor),
                (models, context) -> models.forEach((block, id) -> {
                    var model = new net.minecraft.client.renderer.block.model.SingleVariant.Unbaked(
                            new net.minecraft.client.renderer.block.model.Variant(id)).asRoot();
                    context.registerBlockStateResolver(block,
                            resolver -> resolver.setModel(block.defaultBlockState(), model));
                }));
    }

    private static Map<Block, Identifier> blockModels(ResourceManager resources) {
        var result = new HashMap<Block, Identifier>();
        for (var entry : entries.values()) {
            if (!(entry.item() instanceof BlockItem block)) continue;
            var model = blockModel(resources, entry.model());
            // Before the server pack arrives, use the carrier's normal block model.
            if (model == null && entry.carrier() instanceof BlockItem carrier) {
                var fallback = BuiltInRegistries.BLOCK.getKey(carrier.getBlock()).withPrefix("block/");
                model = resources.getResource(fallback.withPrefix("models/").withSuffix(".json")).isPresent()
                        ? fallback : Identifier.withDefaultNamespace("block/stone");
            }
            if (model != null) result.put(block.getBlock(), model);
        }
        return result;
    }

    private static Identifier blockModel(ResourceManager resources, Identifier item) {
        if (item == null) return null;
        var definition = resources.getResource(item.withPrefix("items/").withSuffix(".json"));
        if (definition.isPresent()) {
            try (var stream = definition.get().open()) {
                var bytes = stream.readNBytes(16385);
                if (bytes.length > 16384) return null;
                var root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                var model = root.getAsJsonObject("model");
                if (!"minecraft:model".equals(model.get("type").getAsString())) return null;
                item = Identifier.tryParse(model.get("model").getAsString());
            } catch (IOException | RuntimeException invalidModel) {
                return null;
            }
        }
        return item != null && resources.getResource(item.withPrefix("models/").withSuffix(".json")).isPresent()
                ? item : null;
    }

    public static boolean registered(Item item) {
        return identities.containsKey(item);
    }

    /** Resolve a local ID from either the original carrier or its client presentation. */
    public static String identityOf(ItemStack stack) {
        String known = identities.get(stack.getItem());
        if (known != null) return known;
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        return data.copyTag().getCompound("PublicBukkitValues")
                .flatMap(tag -> tag.getString("expertbridge:custom_item_type")).orElse(null);
    }

    public static ItemStack display(ItemStack stack) {
        return display(identityOf(stack), stack);
    }

    /** Display only. The inventory and every outgoing packet retain the original server stack. */
    public static ItemStack display(String identity, ItemStack stack) {
        var entry = entries.get(identity);
        if (entry == null || !stack.is(entry.carrier())) return stack;
        var result = stack.transmuteCopy(entry.item(), stack.getCount());
        var component = net.minecraft.core.component.DataComponents.ITEM_MODEL;
        // A server carrier can explicitly clear the default item model. That
        // removal must not erase the registered model of the local item.
        var model = stack.get(component);
        if (model == null || model.equals(BuiltInRegistries.ITEM.getKey(entry.carrier())))
            model = entry.model() == null ? BuiltInRegistries.ITEM.getKey(entry.carrier()) : entry.model();
        result.set(component, model);
        return result;
    }
}
