package dev.expertbridge.forge;

import dev.expertbridge.minecraft.*;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.*;

import java.util.function.Consumer;

@Mod("expertbridge")
public final class ForgeBridge {
    public static Consumer<byte[]> clientReceiver =
            bytes -> {
                throw new IllegalStateException("Client handler not initialized");
            };
    public static final Channel<CustomPacketPayload> CHANNEL =
            ChannelBuilder.named("expertbridge:main")
                    .networkProtocolVersion(1)
                    .optional()
                    .payloadChannel()
                    .protocol(NetworkProtocol.PLAY)
                    .bidirectional()
                    .addMain(
                            BridgePayload.TYPE,
                            StreamCodec.of(
                                    (RegistryFriendlyByteBuf b, BridgePayload p) ->
                                            b.writeBytes(p.bytes()),
                                    b -> BridgePayload.CODEC.decode(b)),
                            (p, c) -> {
                                if (c.isServerSide()) {
                                    var player = c.getSender();
                                    if (player != null) NativeServer.receive(player, p.bytes());
                                } else clientReceiver.accept(p.bytes());
                            })
                    .addMain(
                            InternalPayload.TYPE,
                            StreamCodec.of(
                                    (RegistryFriendlyByteBuf b, InternalPayload p) ->
                                            b.writeBytes(p.bytes()),
                                    b -> InternalPayload.CODEC.decode(b)),
                            (p, c) -> {
                                if (c.isServerSide() && c.getSender() != null)
                                    NativeServer.receiveInternal(c.getSender(), p.bytes());
                                else
                                    com.mojang.logging.LogUtils.getLogger()
                                            .warn(
                                                    "Ignored server-only ExpertBridge payload on"
                                                            + " client");
                            })
                    .build();

    public ForgeBridge() {
        NativeServer.transport(
                (p, b) -> CHANNEL.send(new BridgePayload(b), p.connection.getConnection()),
                (p, b) -> CHANNEL.send(new InternalPayload(b), p.connection.getConnection()));
        net.minecraftforge.event.RegisterCommandsEvent.BUS.addListener(
                e -> NativeServer.registerCommands(e.getDispatcher()));
        ServerStartedEvent.BUS.addListener(e -> NativeServer.start(e.getServer()));
        ServerStoppingEvent.BUS.addListener(e -> NativeServer.stop());
        TickEvent.ServerTickEvent.Post.BUS.addListener(e -> NativeServer.tick());
        PlayerEvent.PlayerLoggedInEvent.BUS.addListener(
                e -> {
                    if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)
                        NativeServer.join(p);
                });
        PlayerEvent.PlayerLoggedOutEvent.BUS.addListener(
                e -> {
                    if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)
                        NativeServer.quit(p);
                });
    }
}
