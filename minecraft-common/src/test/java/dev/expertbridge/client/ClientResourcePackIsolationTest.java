package dev.expertbridge.client;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ClientResourcePackIsolationTest {
    private static final Identifier SESSION_ASSET =
            Identifier.fromNamespaceAndPath("session_ui", "textures/gui/panel.png");

    @Test
    void loadedClientNamespaceCannotBeReusedForGuiAssets() {
        var nativePack = new TestPack(Set.of("trustedmod"), Map.of(
                Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/status.png"), new byte[]{1}));
        var incoming = Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/panel.png");

        assertNotNull(ClientResourcePacks.isolationConflict(List.of(nativePack), "trustedmod", List.of(incoming)));
    }

    @Test
    void existingIdentifierCannotHideBehindIncompleteNamespaceMetadata() {
        var nativePack = new TestPack(Set.of(), Map.of(SESSION_ASSET, new byte[]{1}));

        assertNotNull(ClientResourcePacks.isolationConflict(List.of(nativePack), "session_ui", List.of(SESSION_ASSET)));
    }

    @Test
    void freshServerNamespaceRemainsAvailable() {
        var nativePack = new TestPack(Set.of("trustedmod"), Map.of(
                Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/status.png"), new byte[]{1}));

        assertNull(ClientResourcePacks.isolationConflict(List.of(nativePack), "session_ui", List.of(SESSION_ASSET)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void nativeReloadDiscardsCollidingGuiAndStillMountsIndependentGui() throws ReflectiveOperationException {
        var field = ClientResourcePacks.class.getDeclaredField("packs");
        field.setAccessible(true);
        var pending = (Map<String, Map<Identifier, byte[]>>) field.get(null);
        var nativePack = new TestPack(Set.of("session_ui"), Map.of());
        var other = Identifier.fromNamespaceAndPath("other_ui", "textures/gui/panel.png");
        pending.put("session_ui", Map.of(SESSION_ASSET, new byte[]{1}));
        pending.put("other_ui", Map.of(other, new byte[]{2}));
        try {
            var stack = ClientResourcePacks.append(List.of(nativePack));
            assertEquals(2, stack.size());
            assertEquals(nativePack, stack.getFirst());
            assertNotNull(stack.getLast().getResource(PackType.CLIENT_RESOURCES, other));
            assertFalse(pending.containsKey("session_ui"));
        } finally {
            pending.remove("other_ui");
            pending.remove("session_ui");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void retiringGuiTexturesUsesTheActualPreviousAndNextSnapshots() throws ReflectiveOperationException {
        var field = ClientResourcePacks.class.getDeclaredField("packs");
        field.setAccessible(true);
        var pending = (Map<String, Map<Identifier, byte[]>>) field.get(null);
        var kept = Identifier.fromNamespaceAndPath("session_ui", "textures/gui/button.png");
        var font = Identifier.fromNamespaceAndPath("session_ui", "font/example.ttf");
        var local = Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/status.png");
        var nativePack = new TestPack(Set.of("trustedmod"), Map.of(local, new byte[]{1}));
        pending.put("session_ui", Map.of(SESSION_ASSET, new byte[]{1}, kept, new byte[]{2}, font, new byte[]{3}));
        try {
            var old = ClientResourcePacks.append(List.of(nativePack));
            pending.put("session_ui", Map.of(kept, new byte[]{4}));
            var updated = ClientResourcePacks.append(List.of(nativePack));
            var released = new ArrayList<Identifier>();
            var registered = List.of(SESSION_ASSET, kept, local);
            try (var previous = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, old)) {
                ClientResourcePacks.retireMissingTextures(previous, updated, registered.stream(), released::add);
            }
            assertEquals(List.of(SESSION_ASSET), released);

            pending.remove("session_ui");
            try (var previous = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, updated)) {
                ClientResourcePacks.retireMissingTextures(previous, List.of(nativePack), registered.stream(), released::add);
            }
            assertEquals(List.of(SESSION_ASSET, kept), released);
        } finally {
            pending.remove("session_ui");
        }
    }

    @Test
    void retiresOnlyRegisteredTexturesLostWithADownloadedPack() {
        var removed = Identifier.fromNamespaceAndPath("fixture", "textures/entity/equipment/humanoid/removed.png");
        var fallback = Identifier.fromNamespaceAndPath("fixture", "textures/entity/equipment/humanoid/fallback.png");
        var replaced = Identifier.fromNamespaceAndPath("fixture", "textures/entity/equipment/humanoid/replaced.png");
        var unbound = Identifier.fromNamespaceAndPath("fixture", "textures/entity/equipment/humanoid/unbound.png");
        var localOnly = Identifier.fromNamespaceAndPath("fixture", "textures/gui/local.png");
        var item = new byte[]{1};
        var local = new TestPack(Set.of("fixture"), Map.of(fallback, item, localOnly, item), "local", PackSource.DEFAULT);
        var downloaded = new TestPack(Set.of("fixture"), Map.of(removed, item, fallback, item, replaced, item, unbound, item));
        var replacement = new TestPack(Set.of("fixture"), Map.of(replaced, new byte[]{2}), "different-download", PackSource.SERVER);
        var released = new ArrayList<Identifier>();
        try (var previous = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(local, downloaded))) {
            ClientResourcePacks.retireMissingTextures(previous, List.of(local, replacement),
                    List.of(removed, fallback, replaced, localOnly).stream(), released::add);
        }
        assertEquals(List.of(removed), released);
    }

    private record TestPack(Set<String> namespaces, Map<Identifier, byte[]> resources, String id, PackSource source)
            implements PackResources {
        TestPack(Set<String> namespaces, Map<Identifier, byte[]> resources) {
            this(namespaces, resources, "native-test", PackSource.SERVER);
        }
        @Override public IoSupplier<InputStream> getRootResource(String... path) { return null; }
        @Override public IoSupplier<InputStream> getResource(PackType type, Identifier id) {
            byte[] data = type == PackType.CLIENT_RESOURCES ? resources.get(id) : null;
            return data == null ? null : () -> new ByteArrayInputStream(data);
        }
        @Override public void listResources(PackType type, String namespace, String path, ResourceOutput output) {}
        @Override public Set<String> getNamespaces(PackType type) {
            return type == PackType.CLIENT_RESOURCES ? namespaces : Set.of();
        }
        @Override public <T> T getMetadataSection(MetadataSectionType<T> type) { return null; }
        @Override public PackLocationInfo location() {
            return new PackLocationInfo(id, Component.literal("Native test pack"), source, Optional.empty());
        }
        @Override public void close() {}
    }
}
