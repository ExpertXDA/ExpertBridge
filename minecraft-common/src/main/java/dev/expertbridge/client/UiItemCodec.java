package dev.expertbridge.client;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.expertbridge.core.UiSupport;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

public final class UiItemCodec {
    private UiItemCodec() {}

    public static ItemStack decode(String json) {
        try {
            UiSupport.itemJson(json);
            if (json.isEmpty()) return ItemStack.EMPTY;
            var mc = Minecraft.getInstance();
            if (mc.level == null) throw new IllegalStateException("UI item outside world");
            return ItemStack.CODEC
                    .parse(
                            mc.level.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                            JsonParser.parseString(json))
                    .getOrThrow();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Unsupported UI item data", e);
        }
    }
}
