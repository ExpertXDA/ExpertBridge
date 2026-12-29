package dev.expertbridge.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ClientReleaseCheckTest {
    private static final String HASH = "1234567890abcdef".repeat(4);
    private static final String ROOT = "https://github.com/ExpertXDA/ExpertBridge/releases/download/v4.1.2/";

    @Test
    void offersOnlyTheInstalledLoaderFromANewerStableRelease() {
        var release = release(false, "v4.1.2");
        for (String loader : new String[]{"fabric", "forge", "neoforge"}) {
            var candidate = ClientReleaseCheck.candidate(release, "4.1.1", loader).orElseThrow();
            var offer = ClientReleaseCheck.verifyInventory(inventory("1.21.11", loader), candidate, loader, "1.21.11").orElseThrow();
            assertEquals("4.1.2", offer.version());
            assertEquals(ROOT + "expertbridge-4.1.2-" + loader + ".jar", offer.download().toString());
        }
        assertTrue(ClientReleaseCheck.candidate(release, "4.1.2", "fabric").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release, "4.2.0", "fabric").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release, "4.1.1", "quilt").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release(true, "v4.1.2"), "4.1.1", "fabric").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release(false, "v4.1.2-beta.1"), "4.1.1", "fabric").isEmpty());
    }

    @Test
    void displaysVerifiedReleaseNotesAsBoundedPlainText() {
        var release = com.google.gson.JsonParser.parseString(release(false, "v4.1.2")).getAsJsonObject();
        release.addProperty("body", "## New\n- **Bridge** §c\u202e");
        var candidate = ClientReleaseCheck.candidate(release.toString(), "4.1.1", "fabric").orElseThrow();
        var offer = ClientReleaseCheck.verifyInventory(inventory("1.21.11", "fabric"), candidate, "fabric", "1.21.11").orElseThrow();
        assertEquals("New\n• Bridge c", offer.notes());
        assertTrue(dev.expertbridge.core.ReleaseNotes.plain("a".repeat(12_001)).endsWith("…"));
        assertEquals("", dev.expertbridge.core.ReleaseNotes.plain(null));
    }

    @Test
    void skipsAnIncompatibleOrInconsistentRelease() {
        var release = release(false, "v4.1.2");
        var candidate = ClientReleaseCheck.candidate(release, "4.1.1", "fabric").orElseThrow();
        assertTrue(ClientReleaseCheck.verifyInventory(inventory("1.21.10", "fabric"), candidate, "fabric", "1.21.11").isEmpty());
        assertTrue(ClientReleaseCheck.verifyInventory(inventory("1.21.11", "forge"), candidate, "fabric", "1.21.11").isEmpty());
        assertTrue(ClientReleaseCheck.verifyInventory(inventory("1.21.11", "fabric").replace(HASH, "0".repeat(64)),
                candidate, "fabric", "1.21.11").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release.replace("github.com", "example.com"), "4.1.1", "fabric").isEmpty());
        assertTrue(ClientReleaseCheck.candidate(release.replace("\"draft\":false", "\"draft\":true"), "4.1.1", "fabric").isEmpty());
    }

    @Test
    void followsOnlyGitHubHttpsAssetRedirects() throws IOException {
        assertEquals("release-assets.githubusercontent.com",
                ClientReleaseCheck.assetRedirect("https://release-assets.githubusercontent.com/files/asset").getHost());
        assertThrows(IOException.class, () -> ClientReleaseCheck.assetRedirect("https://example.com/INVENTORY.json"));
        assertThrows(IOException.class, () -> ClientReleaseCheck.assetRedirect("http://release-assets.githubusercontent.com/files/asset"));
    }

    private static String inventory(String minecraft, String loader) {
        return """
                {"version":"4.1.2","minecraft":"%s","jars":{"%s":
                    {"file":"expertbridge-4.1.2-%s.jar","sha256":"%s"}}}
                """.formatted(minecraft, loader, loader, HASH);
    }

    private static String release(boolean prerelease, String tag) {
        return """
                {"tag_name":"%s","draft":false,"prerelease":%b,"assets":[%s,%s,%s,%s]}
                """.formatted(tag, prerelease, asset("expertbridge-4.1.2-fabric.jar"), asset("expertbridge-4.1.2-forge.jar"),
                asset("expertbridge-4.1.2-neoforge.jar"), asset("INVENTORY.json"));
    }

    private static String asset(String name) {
        return """
                {"name":"%s","state":"uploaded","size":15000,"digest":"sha256:%s","browser_download_url":"%s%s"}
                """.formatted(name, HASH, ROOT, name);
    }
}
