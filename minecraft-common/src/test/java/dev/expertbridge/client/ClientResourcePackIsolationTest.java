package dev.expertbridge.client;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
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
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientResourcePackIsolationTest {
    private static final Identifier SESSION_ASSET =
            Identifier.fromNamespaceAndPath("session_ui", "textures/gui/panel.png");

    @Test
    void loadedClientNamespaceCannotBeReusedForGuiAssets() {
        var nativePack = new TestPack(Set.of("trustedmod"), Map.of(
                Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/status.png"), new byte[]{1}));
        var incoming = Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/panel.png");

        assertThrows(IllegalArgumentException.class, () -> ClientResourcePacks.requireIsolatedNamespace(
                List.of(nativePack), "trustedmod", List.of(incoming)));
    }

    @Test
    void existingIdentifierCannotHideBehindIncompleteNamespaceMetadata() {
        var nativePack = new TestPack(Set.of(), Map.of(SESSION_ASSET, new byte[]{1}));

        assertThrows(IllegalArgumentException.class, () -> ClientResourcePacks.requireIsolatedNamespace(
                List.of(nativePack), "session_ui", List.of(SESSION_ASSET)));
    }

    @Test
    void freshServerNamespaceRemainsAvailable() {
        var nativePack = new TestPack(Set.of("trustedmod"), Map.of(
                Identifier.fromNamespaceAndPath("trustedmod", "textures/gui/status.png"), new byte[]{1}));

        assertDoesNotThrow(() -> ClientResourcePacks.requireIsolatedNamespace(
                List.of(nativePack), "session_ui", List.of(SESSION_ASSET)));
    }

    private record TestPack(Set<String> namespaces, Map<Identifier, byte[]> resources) implements PackResources {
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
            return new PackLocationInfo("native-test", Component.literal("Native test pack"),
                    PackSource.SERVER, Optional.empty());
        }
        @Override public void close() {}
    }
}
