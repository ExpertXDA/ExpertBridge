package dev.expertbridge.paper;

import dev.expertbridge.api.ItemStores;
import dev.expertbridge.api.WorldVisuals;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;

/** Public Paper adapter for converting native content on the server thread. */
public final class PaperContent {
    private static DisplayCodec displayCodec;

    private PaperContent() {}

    public static ItemStores.Item encodeItem(ItemStack item) { return PaperItems.encode(item); }

    public static ItemStack decodeItem(ItemStores.Item item) { return PaperItems.decode(item); }

    /**
     * Captures a native display's metadata for WorldVisuals, Blueprints or NetworkVisuals.
     * A detached display created through World.createEntity is sufficient.
     */
    public static WorldVisuals.DisplayTemplate displayTemplate(Display display) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Display capture requires the server thread");
        WorldVisuals.DisplayKind kind = switch (display) {
            case BlockDisplay block -> WorldVisuals.DisplayKind.BLOCK;
            case ItemDisplay item -> WorldVisuals.DisplayKind.ITEM;
            case TextDisplay text -> WorldVisuals.DisplayKind.TEXT;
            default -> throw new IllegalArgumentException("Unsupported native display kind");
        };
        try {
            if (displayCodec == null) displayCodec = new DisplayCodec();
            return new WorldVisuals.DisplayTemplate(kind, displayCodec.encode(display));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not encode native display metadata on this Paper version", error);
        }
    }

    private static final class DisplayCodec {
        private final Method bufferFactory, readableBytes, readBytes, release;
        private final Method getServer, registryAccess, encode, itemValue, entityData;
        private final Constructor<?> registryBuffer, metadataPacket;
        private final Object codec;
        private final Field items;
        private final ClassValue<Method> handles = new ClassValue<>() {
            @Override protected Method computeValue(Class<?> type) {
                try {
                    return type.getMethod("getHandle");
                } catch (NoSuchMethodException error) {
                    throw new IllegalStateException("Native display handle unavailable", error);
                }
            }
        };

        DisplayCodec() throws ReflectiveOperationException {
            var rawBuffer = Class.forName("io.netty.buffer.ByteBuf");
            bufferFactory = Class.forName("io.netty.buffer.Unpooled").getMethod("buffer");
            readableBytes = rawBuffer.getMethod("readableBytes");
            readBytes = rawBuffer.getMethod("readBytes", byte[].class);
            release = rawBuffer.getMethod("release");
            getServer = Bukkit.getServer().getClass().getMethod("getServer");
            registryAccess = getServer.getReturnType().getMethod("registryAccess");
            registryBuffer = Class.forName("net.minecraft.network.RegistryFriendlyByteBuf")
                    .getConstructor(rawBuffer, Class.forName("net.minecraft.core.RegistryAccess"));
            var packetType = Class.forName("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket");
            metadataPacket = packetType.getConstructor(int.class, List.class);
            codec = packetType.getField("STREAM_CODEC").get(null);
            encode = Class.forName("net.minecraft.network.codec.StreamCodec").getMethod("encode", Object.class, Object.class);
            entityData = Class.forName("net.minecraft.world.entity.Entity").getMethod("getEntityData");
            var dataItem = Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataItem");
            itemValue = dataItem.getMethod("value");
            items = Arrays.stream(entityData.getReturnType().getDeclaredFields())
                    .filter(field -> field.getType().isArray() && field.getType().getComponentType() == dataItem)
                    .findFirst().orElseThrow(() -> new NoSuchFieldException("SynchedEntityData item array"));
            items.setAccessible(true);
        }

        byte[] encode(Display display) throws ReflectiveOperationException {
            var values = new ArrayList<>();
            Object handle = handles.get(display.getClass()).invoke(display);
            for (Object item : (Object[]) items.get(entityData.invoke(handle))) {
                if (item != null) values.add(itemValue.invoke(item));
            }
            var packet = metadataPacket.newInstance(0, values);
            var registry = registryAccess.invoke(getServer.invoke(Bukkit.getServer()));
            Object buffer = bufferFactory.invoke(null);
            try {
                encode.invoke(codec, registryBuffer.newInstance(buffer, registry), packet);
                var result = new byte[(int) readableBytes.invoke(buffer)];
                readBytes.invoke(buffer, (Object) result);
                return result;
            } finally {
                release.invoke(buffer);
            }
        }
    }
}
