package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.NativeModelPack;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class NativeModelPackTest {
    private static final ActionId PACK = new ActionId("demo:pack");

    @Test
    void indexesBothNativeModelKindsAndHashesTheExactArchive() throws Exception {
        byte[] zip = zip(Map.of("pack.mcmeta", "{}",
                "assets/demo/items/rod.json", "{}", "assets/demo/equipment/coat.json", "{}",
                "assets/demo/models/item/rod.json", "{}"));
        var result = NativeModelPack.inspect(PACK, 2, zip);
        assertEquals(2, result.revision());
        assertEquals(Set.of(new ActionId("demo:rod")), result.itemModels());
        assertEquals(Set.of(new ActionId("demo:coat")), result.equipmentModels());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip)), result.sha1());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip)), result.sha256());
    }

    @Test
    void rejectsUnsafeEntriesAndPacksWithoutNativeModels() throws Exception {
        var unsafe = zip(Map.of("pack.mcmeta", "{}", "assets/demo/items/rod.json", "{}", "../rod.json", "{}"));
        assertThrows(IllegalArgumentException.class, () -> NativeModelPack.inspect(PACK, 1, unsafe));
        var withoutModels = zip(Map.of("pack.mcmeta", "{}", "assets/demo/models/item/rod.json", "{}"));
        assertThrows(IllegalArgumentException.class, () -> NativeModelPack.inspect(PACK, 1, withoutModels));
    }

    private static byte[] zip(Map<String, String> files) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(buffer)) {
            for (var entry : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }
}
