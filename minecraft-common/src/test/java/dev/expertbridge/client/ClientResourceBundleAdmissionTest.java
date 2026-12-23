package dev.expertbridge.client;

import dev.expertbridge.core.VisualWire;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientResourceBundleAdmissionTest {
    @Test void delayedSecondStreamPreservesFirstWhenAnAssemblySlotIsFree() {
        byte[] bytes = new byte[16_384];
        String hash = "a".repeat(64);
        long delayed = TimeUnit.SECONDS.toNanos(6);
        try {
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("first", hash, 0, 3, 49_152, bytes), 1, "test", 0));
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("second", hash, 0, 3, 49_152, bytes), 1, "test", delayed));
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("first", hash, 1, 3, 49_152, bytes), 1, "test", delayed));
        } finally {
            ClientResourceBundle.clear();
        }
    }

    @Test void duplicateFirstChunkIsIdempotentButConflictingRestartIsRejected() {
        byte[] bytes = new byte[16_384];
        String hash = "a".repeat(64);
        try {
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("admission_test", hash, 0, 3, 49_152, bytes), 1, "test"));
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("admission_test", hash, 0, 3, 49_152, bytes), 1, "test"));

            byte[] conflicting = bytes.clone();
            conflicting[0] = 1;
            assertFalse(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("admission_test", hash, 0, 3, 49_152, conflicting), 1, "test"));
            assertTrue(ClientResourceBundle.accept(
                    new VisualWire.ResourceChunk("admission_test", hash, 1, 3, 49_152, bytes), 1, "test"));
        } finally {
            ClientResourceBundle.clear();
        }
    }

    @Test void directoryPayloadIsRejectedWithinSharedExpansionBudget() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> ClientResourceBundle.readArchiveEntries(
                archive("padding/", 1), () -> true, (path, bytes) -> {}));
        assertThrows(IllegalArgumentException.class, () -> ClientResourceBundle.readArchiveEntries(
                archive("padding/", 32 * 1024 * 1024 + 1), () -> true, (path, bytes) -> {}));
    }

    @Test void cancellationStopsReadingInsideEntry() throws Exception {
        var checks = new AtomicInteger();
        assertFalse(ClientResourceBundle.readArchiveEntries(archive("ignored.bin", 64 * 1024),
                () -> checks.incrementAndGet() < 4, (path, bytes) -> {
                    throw new AssertionError("Cancelled entry must not be dispatched");
                }));
    }

    @Test void emptyDirectoriesAndRegularFilesRemainAccepted() throws Exception {
        assertTrue(ClientResourceBundle.readArchiveEntries(
                archive("empty/", 0), () -> true, (path, bytes) -> {}));
        var files = new LinkedHashMap<String, byte[]>();
        assertTrue(ClientResourceBundle.readArchiveEntries(
                archive("assets/example/file.bin", 3), () -> true, files::put));
        assertArrayEquals(new byte[3], files.get("assets/example/file.bin"));
    }

    private static InputStream archive(String name, int size) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(name));
            byte[] block = new byte[8192];
            while (size > 0) {
                int write = Math.min(size, block.length);
                zip.write(block, 0, write);
                size -= write;
            }
            zip.closeEntry();
        }
        return new ByteArrayInputStream(output.toByteArray());
    }
}
