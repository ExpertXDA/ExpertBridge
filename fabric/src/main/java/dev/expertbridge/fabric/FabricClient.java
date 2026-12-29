package dev.expertbridge.fabric;

import dev.expertbridge.client.BridgeKeyControls;
import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.client.ClientResourcePacks;
import dev.expertbridge.client.ClientUpdateNotice;
import dev.expertbridge.client.FabricWorkbenchButton;
import dev.expertbridge.core.Wire;
import dev.expertbridge.fabric.jei.ServerRecipes;
import dev.expertbridge.minecraft.BridgePayload;
import dev.expertbridge.appearance.client.AppearanceClient;
import dev.expertresourcepacks.api.PackCoordination;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class FabricClient implements ClientModInitializer {
    private static boolean supportsNativePackBatches(PackCoordination provider) {
        try {
            // A standalone ERP can take precedence over the bundled copy.
            return provider.getClass().getMethod("sealVanillaBatch", java.util.Set.class)
                    .getDeclaringClass() != PackCoordination.class;
        } catch (NoSuchMethodException olderStandalone) {
            return false;
        }
    }

    private record ConfiguredPackCapability() implements CustomPacketPayload {
        private static final Type<ConfiguredPackCapability> TYPE =
                new Type<>(Identifier.parse(Wire.CONFIGURED_PACK_CHANNEL));

        @Override public Type<ConfiguredPackCapability> type() { return TYPE; }
    }

    public void onInitializeClient() {
        NativeCatalog.registerModelResolvers();
        FabricLookNames.initialize();
        FabricCreativeCatalog.initialize();
        FabricWorkbenchButton.initialize();
        FabricLoader loader = FabricLoader.getInstance();
        if (loader.isModLoaded("jei")) ServerRecipes.initialize();
        ClientUpdateNotice.start("fabric", () -> loader.getModContainer("expertbridge").orElseThrow()
                .getOrigin().getPaths().getFirst());
        BridgeKeyControls.modNames(id -> dev.expertbridge.appearance.client.AppearanceSession.owns(id) ? dev.expertbridge.appearance.client.AppearanceSession.label() : loader.getModContainer(id)
                .map(mod -> mod.getMetadata().getName()).orElse(null));
        var providers = loader.getEntrypoints(PackCoordination.ENTRYPOINT, PackCoordination.class);
        if (providers.size() != 1) throw new IllegalStateException("ExpertBridge requires one ERP coordination provider");
        PackCoordination coordinator = providers.getFirst();
        boolean packBatches = supportsNativePackBatches(coordinator);
        ClientResourcePacks.coordinateWith(new ClientResourcePacks.Coordination() {
            private boolean progressSupported = true;

            @Override public void showProgress(String id, String stage, long completed, long total) {
                if (!progressSupported) return;
                try { coordinator.showProgress(id, stage, completed, total); }
                catch (NoSuchMethodError olderStandalone) { progressSupported = false; }
            }

            @Override public void hideProgress(String id) {
                if (!progressSupported) return;
                try { coordinator.hideProgress(id); }
                catch (NoSuchMethodError olderStandalone) { progressSupported = false; }
            }

            @Override public java.util.concurrent.CompletableFuture<Void> stage(ClientResourcePacks.StagedChange change) {
                return coordinator.stage(new PackCoordination.Change() {
                    @Override public boolean publish() { return change.publish(); }
                    @Override public void rollback() { change.rollback(); }
                }).toCompletableFuture();
            }

            @Override public void expectVanilla(java.util.UUID pack) {
                coordinator.expectVanilla(pack);
            }
            @Override public boolean supportsNativePackBatches() {
                return packBatches;
            }
            @Override public void sealVanillaBatch(java.util.Set<java.util.UUID> packs) {
                coordinator.sealVanillaBatch(packs);
            }

            @Override public ClientResourcePacks.CollectionWindow open() {
                PackCoordination.Window window = coordinator.open();
                return new ClientResourcePacks.CollectionWindow() {
                    @Override public void progress() { window.progress(); }
                    @Override public void close() { window.close(); }
                };
            }
        });
        ClientBridge.animationCompatibility(loader::isModLoaded);
        PayloadTypeRegistry.configurationS2C().register(ConfiguredPackCapability.TYPE,
                StreamCodec.unit(new ConfiguredPackCapability()));
        ClientConfigurationNetworking.registerGlobalReceiver(ConfiguredPackCapability.TYPE, (payload, context) -> {});
        ClientBridge.sender(bytes -> ClientPlayNetworking.send(new BridgePayload(bytes)));
        ClientPlayNetworking.registerGlobalReceiver(
                BridgePayload.TYPE,
                (payload, ctx) ->
                        ctx.client().execute(() -> ClientBridge.receive(payload.bytes())));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ClientBridge.join());
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> ClientBridge.departure());
        AppearanceClient.initialize();
    }
}
