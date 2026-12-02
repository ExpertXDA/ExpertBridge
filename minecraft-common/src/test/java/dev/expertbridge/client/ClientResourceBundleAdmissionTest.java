package dev.expertbridge.client;

import dev.expertbridge.core.VisualWire;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientResourceBundleAdmissionTest {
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
}
