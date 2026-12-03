package dev.expertbridge.fabric;

import dev.expertbridge.client.BridgeKeyControls;
import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.client.ClientResourcePacks;
import dev.expertbridge.minecraft.BridgePayload;
import dev.expertresourcepacks.api.PackCoordination;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricClient implements ClientModInitializer {
    public void onInitializeClient() {
        FabricLoader loader = FabricLoader.getInstance();
        BridgeKeyControls.modNames(id -> loader.getModContainer(id)
                .map(mod -> mod.getMetadata().getName()).orElse(null));
        var providers = loader.getEntrypoints(PackCoordination.ENTRYPOINT, PackCoordination.class);
        if (providers.size() != 1) throw new IllegalStateException("ExpertBridge requires one ERP coordination provider");
        PackCoordination coordinator = providers.getFirst();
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

            @Override public ClientResourcePacks.CollectionWindow open() {
                PackCoordination.Window window = coordinator.open();
                return new ClientResourcePacks.CollectionWindow() {
                    @Override public void progress() { window.progress(); }
                    @Override public void close() { window.close(); }
                };
            }
        });
        ClientBridge.animationCompatibility(loader::isModLoaded);
        ClientBridge.sender(bytes -> ClientPlayNetworking.send(new BridgePayload(bytes)));
        ClientPlayNetworking.registerGlobalReceiver(
                BridgePayload.TYPE,
                (payload, ctx) ->
                        ctx.client().execute(() -> ClientBridge.receive(payload.bytes())));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ClientBridge.join());
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> ClientBridge.departure());
    }
}
