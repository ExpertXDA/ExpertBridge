package dev.expertbridge.fabric;

import dev.expertbridge.client.ClientLookNames;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

final class FabricLookNames {
    private record Policy(int reach) implements CustomPacketPayload {
        private static final Type<Policy> TYPE = new Type<>(Identifier.parse("expertbridge:look_names"));
        private static final StreamCodec<FriendlyByteBuf, Policy> CODEC = StreamCodec.of(
                (out, policy) -> out.writeByte(policy.reach()), in -> new Policy(in.readUnsignedByte()));

        @Override public Type<Policy> type() { return TYPE; }
    }

    static void initialize() {
        PayloadTypeRegistry.playS2C().register(Policy.TYPE, Policy.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Policy.TYPE, (policy, context) ->
                context.client().execute(() -> ClientLookNames.reach(policy.reach())));
        net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents.UNREGISTER.register(
                (handler, sender, client, ids) -> {
                    if (ids.contains(Policy.TYPE.id())) client.execute(() -> ClientLookNames.reach(0));
                });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientLookNames.reach(0));
    }
}
