package dev.expertbridge.client;

import net.minecraft.resources.Identifier;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Restrict the appearance provider to one session-private in-memory namespace. */
public final class AppearanceResources {
    public static final String NAMESPACE = "bridge_appearance";
    private AppearanceResources() {}
    public static long epoch() { return ClientBridge.epoch(); }

    public static Map<Identifier,byte[]> textures(Map<String,byte[]> images) {
        return GuiPackAssets.prepare(NAMESPACE, images);
    }

    public static CompletableFuture<Void> mount(Map<Identifier,byte[]> all, String digest, BooleanSupplier current) {
        for (var id : all.keySet()) {
            if (!id.getNamespace().equals(NAMESPACE)) throw new IllegalArgumentException("foreign namespace");
        }
        return ClientResourcePacks.install(NAMESPACE, digest, all, current);
    }
}
