package dev.expertbridge.paper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.bukkit.entity.Player;

/** Lower-level payloads for clients whose channels are registered by their loader. */
final class PaperCompatibilityPayloads {
    private final Method identifier, handle, send;
    private final Field listener;
    private final Constructor<?> payload, packet;

    PaperCompatibilityPayloads() {
        try {
            var identifierType = Class.forName("net.minecraft.resources.Identifier");
            var wireType = Class.forName("net.minecraft.network.protocol.common.custom.CustomPacketPayload");
            identifier = identifierType.getMethod("parse", String.class);
            handle = Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer").getMethod("getHandle");
            listener = Class.forName("net.minecraft.server.level.ServerPlayer").getField("connection");
            send = Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl")
                    .getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
            payload = Class.forName("net.minecraft.network.protocol.common.custom.DiscardedPayload")
                    .getConstructor(identifierType, byte[].class);
            packet = Class.forName("net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket")
                    .getConstructor(wireType);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Paper media payload channel unavailable", error);
        }
    }

    void send(Player player, String channel, byte[] bytes) {
        try {
            var target = listener.get(handle.invoke(player));
            if (target != null) {
                var body = payload.newInstance(identifier.invoke(null, channel), bytes);
                send.invoke(target, packet.newInstance(body));
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not send media control message", error);
        }
    }
}
