package dev.expertbridge.minecraft;

import dev.expertbridge.core.Wire;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Raw payload bytes match Bukkit plugin messages exactly (no extra byte-array prefix). */
public record InternalPayload(byte[] bytes) implements CustomPacketPayload {
    public static final Type<InternalPayload> TYPE =
            new Type<>(Identifier.parse(dev.expertbridge.core.InternalWire.CHANNEL));
    public static final StreamCodec<FriendlyByteBuf, InternalPayload> CODEC =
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
                        return new InternalPayload(bytes);
                    });

    @Override
    public Type<InternalPayload> type() {
        return TYPE;
    }
}
