package dev.expertbridge.appearance.client;

import com.mojang.logging.LogUtils;
import dev.expertbridge.api.AppearancePack;
import dev.expertbridge.client.AppearanceResources;
import dev.expertbridge.client.ClientSceneExtensions;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.concurrent.CompletableFuture;

/** One optional declarative appearance provider per backend epoch. No remote classes or scripts. */
public final class AppearanceSession {
    private static Scenes scenes;
    private static AutoCloseable hook;
    private static long epoch = -1, deadline, serial;
    private static AppearancePack.Receiver pending;
    private static String namespace, display;
    private static boolean attempted;

    private AppearanceSession() {}

    private record Payload(byte[] bytes) implements CustomPacketPayload {
        static final Type<Payload> TYPE = new Type<>(Identifier.parse(AppearancePack.CHANNEL));
        static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = new StreamCodec<>() {
            @Override public Payload decode(RegistryFriendlyByteBuf in) {
                int size = in.readableBytes();
                if (size > AppearancePack.MAX_FRAME) {
                    in.skipBytes(size);
                    return new Payload(new byte[0]);
                }
                byte[] data = new byte[size];
                in.readBytes(data);
                return new Payload(data);
            }
            @Override public void encode(RegistryFriendlyByteBuf out, Payload p) { out.writeBytes(p.bytes()); }
        };
        @Override public Type<Payload> type() { return TYPE; }
    }

    static void initialize(Scenes renderer) {
        scenes = renderer;
        PayloadTypeRegistry.playC2S().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.playS2C().register(Payload.TYPE, Payload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, c) -> {
            if (c.client().getConnection() == c.player().connection) accept(p.bytes());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> reset());
    }

    static boolean ready() { return hook != null && epoch == AppearanceResources.epoch(); }
    public static boolean owns(String id) { return ready() && id.equals(namespace); }
    public static String label() { return display; }

    static void tick(boolean available) {
        // Respawn and dimension changes can briefly clear player/level without changing the backend.
        if (attempted && (epoch != AppearanceResources.epoch() || !ClientSceneExtensions.connected()
                || Minecraft.getInstance().getConnection() == null || !ClientPlayNetworking.canSend(Payload.TYPE))) {
            reset();
        }
        if (!available) return;
        if (pending != null && System.nanoTime() - deadline > 0) {
            reject(new IllegalArgumentException("transfer timed out"));
        }
        if (!attempted && ClientPlayNetworking.canSend(Payload.TYPE)) {
            attempted = true;
            epoch = AppearanceResources.epoch();
            deadline = System.nanoTime() + 45_000_000_000L;
            pending = new AppearancePack.Receiver();
            ClientPlayNetworking.send(new Payload(AppearancePack.request()));
        }
    }

    private static boolean current(long token) {
        return serial == token && epoch == AppearanceResources.epoch() && ClientSceneExtensions.connected()
                && Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(Payload.TYPE);
    }

    private static void accept(byte[] bytes) {
        long token = serial;
        if (pending == null || !current(token)) return;
        try {
            var result = pending.accept(bytes);
            if (result.isEmpty()) return;
            pending = null;
            byte[] archive = result.get();
            var client = Minecraft.getInstance();
            CompletableFuture.supplyAsync(() -> AppearanceLibrary.read(archive))
                    .thenComposeAsync(data -> {
                        if (!current(token)) return CompletableFuture.completedFuture(null);
                        return AppearanceResources.mount(data.assets(), data.digest(), () -> current(token))
                                .thenApply(v -> data);
                    }, client).whenCompleteAsync((data, failure) -> {
                        if (!current(token)) return;
                        if (failure != null) { reject(failure); return; }
                        try {
                            data.install();
                            namespace = data.namespace();
                            display = data.label();
                            hook = ClientSceneExtensions.register(namespace, scenes);
                            ClientPlayNetworking.send(new Payload(AppearancePack.ready(archive)));
                            LogUtils.getLogger().info("Bridge appearance resources ready ({} entries, {} assets)",
                                    data.catalog().items().size(), data.assets().size());
                        } catch (RuntimeException ex) { reject(ex); }
                    }, client);
        } catch (RuntimeException ex) { reject(ex); }
    }

    private static void reject(Throwable error) {
        LogUtils.getLogger().warn("Rejected Bridge appearance data", error);
        reset();
        attempted = true;
        epoch = AppearanceResources.epoch();
    }

    static void reset() {
        ++serial;
        pending = null;
        attempted = false;
        epoch = -1;
        if (hook != null) {
            try { hook.close(); } catch (Exception ex) { LogUtils.getLogger().warn("Appearance detach", ex); }
            hook = null;
        }
        namespace = display = null;
        AppearanceLibrary.clear();
    }
}
