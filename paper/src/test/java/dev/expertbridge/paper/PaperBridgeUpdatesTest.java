package dev.expertbridge.paper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class PaperBridgeUpdatesTest {
    @TempDir Path temp;

    @Test void offersOnlyNewerStableReleases() throws IOException {
        assertTrue(release("v3.0.10", false, false, "[]", "3.0.9").isPresent());
        assertTrue(release("v3.0.1", false, false, "[]", "3.0.2").isEmpty());
        assertTrue(release("v3.0.1", false, false, "[]", "3.0.1").isEmpty());
        assertTrue(release("v3.0.10", true, false, "[]", "3.0.9").isEmpty());
        assertTrue(release("v3.0.10", false, true, "[]", "3.0.9").isEmpty());
        assertTrue(release("v3.0.10-beta.1", false, false, "[]", "3.0.9").isEmpty());
        assertTrue(release("v3.0.10-dev.1", false, false, "[]", "3.0.9").isEmpty());
        assertTrue(GitHubBridgeReleases.parseRelease("{tag_name:'v3.0.10'}", "3.0.9").isEmpty());
    }

    @Test void keepsLinkWhenAnAssetCannotBeInstalled() throws IOException {
        String metadata = """
                [{"name":"expertbridge-paper-3.0.2.jar","id":1,"size":1000,"state":"uploaded","digest":null},
                 {"name":"expertbridge-3.0.2-fabric.jar","id":2,"size":2000,"state":"uploaded"}]
                """;
        var available = release("v3.0.2", false, false, metadata, "3.0.1").orElseThrow();
        assertNull(available.asset());
        assertEquals("https://github.com/ExpertXDA/ExpertBridge-3/releases/tag/v3.0.2", available.page().toString());
    }

    @Test void rejectsUntrustedAssetRedirects() throws IOException {
        assertEquals("release-assets.githubusercontent.com", GitHubBridgeReleases.assetRedirect(
                "https://release-assets.githubusercontent.com/asset?temporary=example").getHost());
        assertThrows(IOException.class, () -> GitHubBridgeReleases.assetRedirect("https://example.com/asset"));
        assertThrows(IOException.class, () -> GitHubBridgeReleases.assetRedirect("https://release-assets.githubusercontent.com:8443/asset"));
        assertThrows(IOException.class, () -> GitHubBridgeReleases.assetRedirect("https://release-assets.githubusercontent.com@localhost/asset"));
    }

    @Test void verifiesBytesVersionAndPaperApi() throws IOException {
        byte[] content = jarBytes();
        String digest = HexFormat.of().formatHex(GitHubBridgeReleases.sha256().digest(content));
        String assets = """
                [{"name":"expertbridge-paper-3.0.2.jar","id":1,"size":%d,"state":"uploaded","digest":"sha256:%s"}]
                """.formatted(content.length, digest);
        var release = release("v3.0.2", false, false, assets, "3.0.1").orElseThrow();
        Path destination = temp.resolve("candidate.jar");
        GitHubBridgeReleases.writeVerified(new ByteArrayInputStream(content), destination, release);
        GitHubBridgeReleases.verifyJar(destination, "3.0.2", "1.21.11");
        assertTrue(PaperBridgeUpdates.matches(destination, release.asset()));
        assertThrows(IOException.class, () -> GitHubBridgeReleases.verifyJar(destination, "3.0.3", "1.21.11"));
        assertThrows(IOException.class, () -> GitHubBridgeReleases.verifyJar(destination, "3.0.2", "1.21.10"));
        content[0] ^= 1;
        assertThrows(IOException.class, () -> GitHubBridgeReleases.writeVerified(new ByteArrayInputStream(content), destination, release));
    }

    @Test void recordsOnlyRealUpgrades() throws IOException {
        Path state = temp.resolve("last-server-version");
        assertFalse(PaperBridgeUpdates.recordVersion(state, "3.0.0"));
        assertTrue(PaperBridgeUpdates.recordVersion(state, "3.0.1"));
        assertFalse(PaperBridgeUpdates.recordVersion(state, "3.0.1"));
        assertFalse(PaperBridgeUpdates.recordVersion(state, "3.0.0"));
        assertEquals("3.0.0\n", Files.readString(state));
    }

    private static java.util.Optional<GitHubBridgeReleases.Release> release(
            String tag, boolean draft, boolean preview, String assets, String installed) throws IOException {
        return GitHubBridgeReleases.parseRelease("""
                {"tag_name":"%s","draft":%s,"prerelease":%s,"assets":%s}
                """.formatted(tag, draft, preview, assets), installed);
    }

    private static byte[] jarBytes() throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(bytes)) {
            jar.putNextEntry(new JarEntry("plugin.yml"));
            jar.write("""
                    name: ExpertBridge
                    version: 3.0.2
                    main: dev.expertbridge.paper.BridgePlugin
                    api-version: '1.21.11'
                    """.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("dev/expertbridge/paper/BridgePlugin.class"));
            jar.closeEntry();
        }
        return bytes.toByteArray();
    }
}
