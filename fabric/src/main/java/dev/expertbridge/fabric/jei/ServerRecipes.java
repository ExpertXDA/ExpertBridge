package dev.expertbridge.fabric.jei;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

public final class ServerRecipes {
    private static final Gson JSON = new Gson();
    private static final byte PROTOCOL = 4;
    private static final int HEADER = 25;
    private static final int MAX_BYTES = 2_000_000;
    private static final Map<String, Catalog> catalogs = new LinkedHashMap<>();
    private static final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private static ClientLevel level;
    private static int ticks, expected;
    private static long scope, revision;

    record Recipe(Identifier id, Identifier category, ItemStack stationIcon,
                  List<CatalogIngredient> inputs, List<CatalogIngredient> outputs, Row card) {}
    record Category(Identifier id, Component title, ItemStack icon) {}
    record Source(String translationKey, String label, String description) {}
    record Stack(String icon, int count, String variant, String identity) {}
    record Row(String id, String category, String stationIcon, List<Stack> inputs, List<Stack> outputs,
               String heading, List<String> hints, Source source, String footer, String shortcut, List<Integer> grid) {}
    record Section(String id, String title, String icon) {}
    record Payload(String provider, boolean open, List<Section> categories, List<Row> recipes,
                   Set<String> removedVanilla, Set<String> replacedItems) {}
    private record Catalog(List<Category> categories, List<Recipe> recipes, Set<String> removed,
                           Set<String> replaced, long revision, int bytes) {}

    private record Request(byte protocol, long scope) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("expertbridge", "jei_request"));
        static final StreamCodec<FriendlyByteBuf,Request> CODEC = StreamCodec.of(
                (out, packet) -> out.writeByte(packet.protocol()).writeLong(packet.scope()),
                in -> new Request(in.readByte(), in.readLong()));
        @Override public Type<Request> type() { return TYPE; }
    }
    private record Snapshot(byte[] data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("expertbridge", "jei_snapshot"));
        static final StreamCodec<FriendlyByteBuf,Snapshot> CODEC = StreamCodec.of(
                (out, packet) -> out.writeBytes(packet.data()), in -> {
                    if (in.readableBytes() > 16_000 + HEADER) throw new IllegalArgumentException("Oversized recipe frame");
                    byte[] data = new byte[in.readableBytes()];
                    in.readBytes(data);
                    return new Snapshot(data);
                });
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    private ServerRecipes() {}

    static boolean available() {
        var loader = FabricLoader.getInstance();
        var jei = loader.getModContainer("jei");
        if (jei.isEmpty()) return false;
        try {
            return jei.get().getMetadata().getVersion().compareTo(Version.parse("27.55.0.122")) >= 0;
        } catch (VersionParsingException invalid) {
            return false;
        }
    }

    public static void initialize() {
        if (!available()) return;
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> container)) return;
            net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((current, event) ->
                    !ServerRecipePlugin.focusSlot(container, mc.mouseHandler.getScaledXPos(mc.getWindow()),
                            mc.mouseHandler.getScaledYPos(mc.getWindow()), com.mojang.blaze3d.platform.InputConstants.getKey(event)));
        });
        PayloadTypeRegistry.playC2S().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.playS2C().register(Snapshot.TYPE, Snapshot.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Snapshot.TYPE,
                (packet, context) -> context.client().execute(() -> accept(packet.data())));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (level != client.level) {
                reset();
                level = client.level;
            }
            if (level == null || ++ticks % 100 != 1) return;
            if (ClientPlayNetworking.canSend(Request.TYPE)) {
                ClientPlayNetworking.send(new Request(PROTOCOL, scope));
            } else if (!catalogs.isEmpty()) reset();
        });
    }

    private static void reset() {
        pending.reset();
        expected = 0;
        ticks = 0;
        scope++;
        level = null;
        if (!catalogs.isEmpty()) {
            catalogs.clear();
            sync();
        }
    }

    static void sync() {
        var categories = new ArrayList<Category>();
        var recipes = new ArrayList<Recipe>();
        var removed = new HashSet<String>();
        var replaced = new HashSet<String>();
        catalogs.values().forEach(catalog -> {
            categories.addAll(catalog.categories());
            recipes.addAll(catalog.recipes());
            removed.addAll(catalog.removed());
            replaced.addAll(catalog.replaced());
        });
        ServerRecipePlugin.sync(categories, recipes, Set.copyOf(removed), Set.copyOf(replaced));
    }

    private static void accept(byte[] data) {
        if (level == null || data.length <= HEADER) return;
        var frame = ByteBuffer.wrap(data);
        if (frame.get() != PROTOCOL || frame.getLong() != scope) return;
        long id = frame.getLong();
        int offset = frame.getInt();
        int size = frame.getInt();
        if (size < 2 || size > MAX_BYTES || offset < 0 || offset > size - frame.remaining()) return;
        if (offset == 0) {
            revision = id;
            expected = size;
            pending.reset();
        }
        if (id != revision || expected != size || offset != pending.size()) return;
        pending.write(data, HEADER, frame.remaining());
        if (pending.size() != size) return;
        try {
            var payload = JSON.fromJson(pending.toString(StandardCharsets.UTF_8), Payload.class);
            String owner = payload.provider();
            if (owner == null || !owner.matches("[a-z0-9_.-]{1,48}")) return;
            var old = catalogs.get(owner);
            if (old != null && id <= old.revision()) return;
            if (payload.open()) {
                if (old != null) ServerRecipePlugin.open(owner);
                return;
            }
            int slots = payload.categories().size();
            int rows = payload.recipes().size();
            int bytes = size;
            for (var entry : catalogs.entrySet()) {
                if (owner.equals(entry.getKey())) continue;
                slots += entry.getValue().categories().size();
                rows += entry.getValue().recipes().size();
                bytes += entry.getValue().bytes();
            }
            if (slots > ServerRecipePlugin.SLOTS || rows > 2048 || bytes > 2 * MAX_BYTES
                    || old == null && catalogs.size() >= 16) return;
            Catalog next = decode(payload, id, size);
            if (next.recipes().isEmpty() && next.removed().isEmpty() && next.replaced().isEmpty()) catalogs.remove(owner);
            else catalogs.put(owner, next);
            sync();
        } catch (RuntimeException invalid) {
            org.slf4j.LoggerFactory.getLogger("ExpertBridge JEI").warn("Invalid server recipe catalog", invalid);
        } finally {
            pending.reset();
            expected = 0;
        }
    }

    private static Catalog decode(Payload payload, long revision, int size) {
        var categories = new LinkedHashMap<String, Category>();
        var recipes = new LinkedHashMap<String, Recipe>();
        for (var section : payload.categories()) {
            if (section.title().isBlank() || section.title().length() > 128 || categories.containsKey(section.id()))
                throw new IllegalArgumentException("Invalid section");
            categories.put(section.id(), new Category(key(payload, section.id()), Component.literal(section.title()), item(section.icon(), 1)));
        }
        for (var row : payload.recipes()) {
            Category category = categories.get(row.category());
            if (category == null || recipes.containsKey(row.id()) || row.inputs().size() > 16
                    || row.outputs().isEmpty() || row.outputs().size() > 12
                    || row.grid() != null && (row.grid().size() != 9 || row.grid().stream()
                        .anyMatch(index -> index == null || index < -1 || index >= row.inputs().size()))
                    || row.hints() != null && (row.hints().size() != 4 || row.hints().stream().anyMatch(java.util.Objects::isNull))
                    || row.source() != null && (row.source().translationKey() == null || row.source().label() == null
                        || row.source().description() == null || !row.inputs().isEmpty() || row.outputs().size() != 1))
                throw new IllegalArgumentException("Invalid recipe");
            recipes.put(row.id(), new Recipe(key(payload, row.id()), category.id(), item(row.stationIcon(), 1),
                    row.inputs().stream().map(stack -> decodeStack(payload, stack)).toList(),
                    row.outputs().stream().map(stack -> decodeStack(payload, stack)).toList(), row));
        }
        return new Catalog(List.copyOf(categories.values()), List.copyOf(recipes.values()),
                Set.copyOf(payload.removedVanilla()), Set.copyOf(payload.replacedItems()), revision, size);
    }

    private static Identifier key(Payload payload, String path) {
        if (path == null || path.isEmpty() || path.length() > 192) throw new IllegalArgumentException("Invalid key");
        return Identifier.fromNamespaceAndPath(payload.provider(), path);
    }

    private static CatalogIngredient decodeStack(Payload payload, Stack stack) {
        if (stack.count() < 1 || stack.count() > 1_000_000) throw new IllegalArgumentException("Invalid count");
        var identity = stack.identity();
        if (identity != null && (identity.length() > 128 || !identity.startsWith(payload.provider() + ":")
                || Identifier.tryParse(identity) == null)) throw new IllegalArgumentException("Invalid item identity");
        var part = new CatalogIngredient(payload.provider(), stack.variant(), identity, item(stack.icon(), stack.count()));
        if (identity == null && stack.variant() != null && (stack.variant().length() > 256 || !stack.variant().contains(":")
                || Identifier.tryParse(stack.variant()) == null || !part.matches(part.stack())))
            throw new IllegalArgumentException("Invalid item variant");
        return part;
    }

    private static ItemStack item(String icon, int count) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var stack = ItemStack.CODEC.parse(ops, JsonParser.parseString(icon)).getOrThrow();
        return stack.copyWithCount(count);
    }
}
