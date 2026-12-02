package dev.expertbridge.minecraft;

import dev.expertbridge.core.Wire;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Raw payload bytes match Bukkit plugin messages exactly (no extra byte-array prefix). */
public record BridgePayload(byte[] bytes) implements CustomPacketPayload {
    public static final Type<BridgePayload> TYPE = new Type<>(Identifier.parse(Wire.CHANNEL));
    public static final StreamCodec<FriendlyByteBuf, BridgePayload> CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        if (p.bytes.length > Wire.MAX_BYTES)
                            throw new IllegalArgumentException("Oversized frame");
                        buf.writeBytes(p.bytes);
                    },
                    buf -> {
                        int n = buf.readableBytes();
                        if (n > Wire.MAX_BYTES)
                            throw new IllegalArgumentException("Oversized frame");
                        byte[] bytes = new byte[n];
                        buf.readBytes(bytes);
                        return new BridgePayload(bytes);
                    });

    @Override
    public Type<BridgePayload> type() {
        return TYPE;
    }
}
