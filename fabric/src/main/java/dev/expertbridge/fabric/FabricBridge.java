package dev.expertbridge.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import dev.expertbridge.minecraft.BridgePayload;
import dev.expertbridge.minecraft.InternalPayload;
import dev.expertbridge.minecraft.NativeServer;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class FabricBridge implements ModInitializer {
    @Override
    public void onInitialize() {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT)
            NativeCatalog.register();
        registerPayloadTypes();
        registerServerEvents();
        registerReceivers();
        CommandRegistrationCallback.EVENT.register(
            (dispatcher, context, selection) -> registerCommands(dispatcher));
    }

    private static void registerPayloadTypes() {
        PayloadTypeRegistry.playC2S().register(BridgePayload.TYPE, BridgePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(InternalPayload.TYPE, InternalPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(InternalPayload.TYPE, InternalPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BridgePayload.TYPE, BridgePayload.CODEC);
    }

    private static void registerServerEvents() {
        ServerLifecycleEvents.SERVER_STARTED.register(NativeServer::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> NativeServer.stop());
        ServerTickEvents.END_SERVER_TICK.register(server -> NativeServer.tick());
        ServerPlayConnectionEvents.JOIN.register(
            (handler, sender, server) -> NativeServer.join(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register(
            (handler, server) -> NativeServer.quit(handler.player));
    }

    private static void registerReceivers() {
        ServerPlayNetworking.registerGlobalReceiver(
            InternalPayload.TYPE,
            (payload, context) -> context.server().execute(
                () -> NativeServer.receiveInternal(context.player(), payload.bytes())));
        ServerPlayNetworking.registerGlobalReceiver(
            BridgePayload.TYPE,
            (payload, context) -> context.server().execute(
                () -> NativeServer.receive(context.player(), payload.bytes())));
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("expertbridge")
            .then(Commands.literal("status").executes(FabricBridge::status))
            .then(Commands.literal("download").executes(FabricBridge::download)));
    }

    private static int status(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        context.getSource().sendSuccess(
            () -> Component.literal("ExpertBridge: " + NativeServer.state(player)), false);
        return 1;
    }

    private static int download(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        NativeServer.download(context.getSource().getPlayerOrException());
        return 1;
    }
}
