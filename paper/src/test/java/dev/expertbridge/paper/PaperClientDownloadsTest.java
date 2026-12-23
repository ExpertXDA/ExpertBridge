package dev.expertbridge.paper;

import net.md_5.bungee.api.chat.ClickEvent;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.EnumMap;

import static dev.expertbridge.paper.PaperClientMessages.Loader;
import static org.junit.jupiter.api.Assertions.*;

class PaperClientDownloadsTest {
    @Test void linksPinBothVersionAndLoaderAndAllowMirrors() {
        assertEquals("https://github.com/owner/downloads/releases/download/v3.0.1/expertbridge-3.0.1-neoforge.jar",
                PaperClientMessages.resolveDownload("owner/downloads", "3.0.1", Loader.NEOFORGE, "").toString());
        assertEquals("https://downloads.example.net/fabric.jar", PaperClientMessages.resolveDownload("owner/downloads",
                "3.0.1-dev.1", Loader.FABRIC, "https://downloads.example.net/fabric.jar").toString());
        assertNull(PaperClientMessages.resolveDownload("owner/downloads", "3.0.1-dev.1", Loader.FABRIC, ""));
        assertNull(PaperClientMessages.resolveDownload("owner/../bad", "3.0.1", Loader.FORGE, "http://wrong.example/foo"));
    }

    @Test void knownLoaderIsAnOpenUrlButtonAndAlternatesAreAvailable() {
        var links = links();
        var row = PaperClientMessages.downloadRow(links, Loader.forBrand("fabric"), true);
        assertEquals("[Скачать для Fabric]  [Другие загрузчики]", row.toPlainText());
        assertEquals(ClickEvent.Action.OPEN_URL, row.getExtra().getFirst().getClickEvent().getAction());
        assertEquals(links.get(Loader.FABRIC).toString(), row.getExtra().getFirst().getClickEvent().getValue());
        assertEquals("/expertbridge download all", row.getExtra().getLast().getClickEvent().getValue());
    }

    @Test void oldConfiguredRepositoryUsesTheRenamedReleaseRepository() {
        assertEquals("https://github.com/ExpertXDA/ExpertBridge/releases/download/v4.0.0/expertbridge-4.0.0-forge.jar",
                PaperClientMessages.resolveDownload("ExpertXDA/ExpertBridge-3", "4.0.0", Loader.FORGE, "").toString());
    }

    @Test void requirementLinksToOneReleasePageOrCustomHttpsDownload() {
        assertEquals(URI.create("https://github.com/ExpertXDA/ExpertBridge/releases/tag/v5.0.0"),
                PaperClientMessages.resolveRequiredDownload("ExpertXDA/ExpertBridge-3", "5.0.0", ""));
        assertEquals(URI.create("https://example.net/modpack"),
                PaperClientMessages.resolveRequiredDownload("owner/repo", "5.0.0", "https://example.net/modpack"));
        assertEquals(URI.create("https://github.com/ExpertXDA/ExpertBridge/releases"),
                PaperClientMessages.resolveRequiredDownload("owner/../bad", "5.0.0-rc.1", "http://example.net"));
    }

    @Test void requirementAdmitsStableFiveOrNewer() {
        assertFalse(PaperClientRequirement.meetsMinimum(null));
        assertFalse(PaperClientRequirement.meetsMinimum("unknown"));
        assertFalse(PaperClientRequirement.meetsMinimum("4.1.1"));
        assertFalse(PaperClientRequirement.meetsMinimum("5.0.0-rc.1"));
        assertTrue(PaperClientRequirement.meetsMinimum("5.0.0"));
        assertTrue(PaperClientRequirement.meetsMinimum("5.0.0+build.1"));
        assertTrue(PaperClientRequirement.meetsMinimum("5.2.0"));
    }

    @Test void unknownOrUnsupportedLoaderGetsTheAvailableChoices() {
        var links = links();
        assertNull(Loader.forBrand("vanilla"));
        assertEquals("[Fabric]  [NeoForge]  [Forge]", PaperClientMessages.downloadRow(links, null, false).toPlainText());
        links.remove(Loader.NEOFORGE);
        assertEquals("[Fabric]  [Forge]", PaperClientMessages.downloadRow(links, Loader.NEOFORGE, false).toPlainText());
    }

    private static EnumMap<Loader, URI> links() {
        var result = new EnumMap<Loader, URI>(Loader.class);
        for (Loader loader : Loader.values())
            result.put(loader, PaperClientMessages.resolveDownload("owner/downloads", "3.0.1", loader, ""));
        return result;
    }
}
