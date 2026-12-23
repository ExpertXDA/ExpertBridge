package dev.expertbridge.client;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientResourcePacksTest {
    @Test
    void mediaOnlyBundleClosesItsPlanAndDoesNotWaitForNativeCoordination() throws Exception {
        var nativeCoordinator = new Coordination();
        var coordinatorField = ClientResourcePacks.class.getDeclaredField("coordinator");
        coordinatorField.setAccessible(true);
        var previous = coordinatorField.get(null);
        ClientResourcePacks.coordinateWith(nativeCoordinator);
        String namespace = "catalog_fixture";
        String hash = "1".repeat(64);
        try {
            ClientResourcePacks.openInitialEnrollment();
            ClientResourcePacks.plan(namespace, hash);
            var ready = ClientResourcePacks.install(namespace, hash, Map.of(), () -> true);
            assertTrue(ready.isDone());
            ready.join();
            assertEquals(2, nativeCoordinator.windows);
            assertEquals(1, nativeCoordinator.closed);
            assertEquals(0, nativeCoordinator.staged);
        } finally {
            ClientResourcePacks.finishLoading(namespace, hash);
            ClientResourcePacks.finishPlan(namespace, hash);
            ClientResourcePacks.sealInitialEnrollment();
            coordinatorField.set(null, previous);
        }
    }

    @Test
    void mediaOnlyReplacementStillStagesRemovalOfAnExistingGuiPack() throws Exception {
        var nativeCoordinator = new Coordination();
        var coordinatorField = ClientResourcePacks.class.getDeclaredField("coordinator");
        coordinatorField.setAccessible(true);
        var previous = coordinatorField.get(null);
        var packsField = ClientResourcePacks.class.getDeclaredField("packs");
        packsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        var packs = (Map<String, Map<Identifier, byte[]>>) packsField.get(null);
        String namespace = "catalog_fixture";
        String hash = "2".repeat(64);
        ClientResourcePacks.coordinateWith(nativeCoordinator);
        packs.put(namespace, Map.of(Identifier.fromNamespaceAndPath(namespace, "textures/gui/fixture.png"), new byte[]{1}));
        try {
            var ready = ClientResourcePacks.install(namespace, hash, Map.of(), () -> true);
            assertFalse(ready.isDone());
            assertEquals(1, nativeCoordinator.staged);
        } finally {
            packs.remove(namespace);
            ClientResourcePacks.finishLoading(namespace, hash);
            coordinatorField.set(null, previous);
        }
    }

    private static final class Coordination implements ClientResourcePacks.Coordination {
        private int staged, closed, windows;

        @Override public CompletableFuture<Void> stage(ClientResourcePacks.StagedChange change) {
            staged++;
            return new CompletableFuture<>();
        }

        @Override public ClientResourcePacks.CollectionWindow open() {
            windows++;
            return new ClientResourcePacks.CollectionWindow() {
                @Override public void progress() {}
                @Override public void close() { closed++; }
            };
        }

        @Override public void expectVanilla(UUID pack) {}
    }
}
