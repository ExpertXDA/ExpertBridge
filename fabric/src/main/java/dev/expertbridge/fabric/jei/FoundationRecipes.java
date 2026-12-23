package dev.expertbridge.fabric.jei;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

public final class FoundationRecipes {
    private static final Gson JSON = new Gson();
    private static final byte PROTOCOL = 3;
    private static final byte LEGACY_PROTOCOL = 2;
    private static final int MAX_SNAPSHOT = 2_000_000;
    private static final int HEADER = 25;
    private static final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private static ClientLevel level;
    private static int ticks;
    private static long scope;
    private static long revision;
    private static byte connectedProtocol;
    private static List<Recipe> recipes = List.of();
    private static Set<String> removedVanilla = Set.of();
    private static Set<String> replacedItems = Set.of();

    record Recipe(String id, String station, ItemStack stationIcon, List<ItemStack> inputs, List<ItemStack> outputs,
                  long milliAm, int ticks, String gate, String category, Drop drop, String vanillaShortcut) {}
    record Drop(String mob, String requirements) {}
    private record Stack(String icon, int count) {}
    private record Row(String id, String station, String stationIcon, List<Stack> inputs, List<Stack> outputs,
                       long milliAm, int ticks, String gate, String category, Drop drop, String vanillaShortcut) {}
    private record Catalogue(Row[] recipes, Set<String> removedVanilla, Set<String> replacedItems) {}
    private record Request(byte protocol, long scope) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("moonstrix", "jei_request"));
        static final StreamCodec<FriendlyByteBuf,Request> CODEC = StreamCodec.of(
                (out, packet) -> out.writeByte(packet.protocol()).writeLong(packet.scope()),
                in -> new Request(in.readByte(), in.readLong()));
        @Override public Type<Request> type() { return TYPE; }
    }
    private record Snapshot(byte[] data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("moonstrix", "jei_snapshot"));
        static final StreamCodec<FriendlyByteBuf,Snapshot> CODEC = StreamCodec.of(
                (out, packet) -> out.writeBytes(packet.data()), in -> {
                    if (in.readableBytes() > 16_000 + HEADER) throw new IllegalArgumentException("Oversized recipe frame");
                    byte[] data = new byte[in.readableBytes()];
                    in.readBytes(data);
                    return new Snapshot(data);
                });
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    private FoundationRecipes() {}

    static boolean available() {
        var loader = FabricLoader.getInstance();
        // Let the standalone add-on own both channels until the player removes it.
        if (loader.isModLoaded("moonstrix_foundation_jei")) return false;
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
            if (level != null && ++ticks % 100 == 1 && ClientPlayNetworking.canSend(Request.TYPE)) {
                byte version = connectedProtocol == PROTOCOL || ticks % 300 != 201 ? PROTOCOL : LEGACY_PROTOCOL;
                ClientPlayNetworking.send(new Request(version, scope));
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("foundationrecipes").executes(context -> FoundationRecipePlugin.open())));
    }

    static List<Recipe> recipes() { return recipes; }
    static Set<String> removedVanilla() { return removedVanilla; }
    static Set<String> replacedItems() { return replacedItems; }

    private static void reset() {
        pending.reset();
        recipes = List.of();
        removedVanilla = Set.of();
        replacedItems = Set.of();
        FoundationRecipePlugin.syncVanilla(removedVanilla, replacedItems);
        FoundationRecipePlugin.sync(recipes);
        revision = 0;
        connectedProtocol = 0;
        scope++;
        ticks = 0;
        level = null;
    }

    private static void accept(byte[] data) {
        if (level == null || data.length <= HEADER) return;
        var frame = ByteBuffer.wrap(data);
        byte version = frame.get();
        if ((version != PROTOCOL && version != LEGACY_PROTOCOL) || version < connectedProtocol || frame.getLong() != scope) return;
        long id = frame.getLong();
        int offset = frame.getInt();
        int size = frame.getInt();
        if (size < 2 || size > MAX_SNAPSHOT || offset < 0 || offset + frame.remaining() > size || id < revision) return;
        if (offset == 0 && id > revision) {
            revision = id;
            pending.reset();
        }
        if (id != revision || offset != pending.size()) return;
        pending.write(data, HEADER, frame.remaining());
        if (pending.size() != size) return;
        try {
            var dataJson = pending.toString(StandardCharsets.UTF_8);
            var catalogue = version == PROTOCOL ? JSON.fromJson(dataJson, Catalogue.class)
                    : new Catalogue(JSON.fromJson(dataJson, Row[].class), Set.of(), Set.of());
            if (catalogue.recipes() == null || catalogue.recipes().length > 1024
                    || catalogue.removedVanilla() == null || catalogue.removedVanilla().size() > 1024) return;
            var decoded = Arrays.stream(catalogue.recipes()).map(FoundationRecipes::decode).toList();
            removedVanilla = Set.copyOf(catalogue.removedVanilla());
            replacedItems = catalogue.replacedItems() == null ? Set.of() : Set.copyOf(catalogue.replacedItems());
            FoundationRecipePlugin.syncVanilla(removedVanilla, replacedItems);
            recipes = decoded;
            connectedProtocol = version;
            FoundationRecipePlugin.sync(recipes);
            org.slf4j.LoggerFactory.getLogger("MoonStrix JEI").info("FOUNDATION_JEI_CLIENT recipes={}", recipes.size());
        } catch (RuntimeException invalid) {
            recipes = List.of();
            FoundationRecipePlugin.sync(recipes);
            org.slf4j.LoggerFactory.getLogger("MoonStrix JEI").warn("Could not read server recipes", invalid);
        } finally {
            pending.reset();
        }
    }

    private static Recipe decode(Row row) {
        return new Recipe(row.id(), row.station(), item(row.stationIcon(), 1),
                row.inputs().stream().map(stack -> item(stack.icon(), stack.count())).toList(),
                row.outputs().stream().map(stack -> item(stack.icon(), stack.count())).toList(),
                row.milliAm(), row.ticks(), row.gate(), row.category() == null ? "foundation" : row.category(), row.drop(),
                row.vanillaShortcut());
    }

    private static ItemStack item(String icon, int count) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var stack = ItemStack.CODEC.parse(ops, JsonParser.parseString(icon)).result().orElse(ItemStack.EMPTY);
        return stack.isEmpty() ? stack : stack.copyWithCount(count);
    }
}
