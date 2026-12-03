package dev.expertbridge.minecraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeServerConfigTest {
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);

    @TempDir Path temp;

    @Test
    void createsOwnerOnlyConfigurationWithDefaults() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path path = temp.resolve("config/expertbridge-server.properties");
        var config = new Properties();

        NativeServerConfig.load(config, path);

        assertEquals(
                FILE_PERMISSIONS,
                Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS));
        assertEquals("false", config.getProperty("proxy.enabled"));
        assertEquals("survival", config.getProperty("identity.server-id"));
    }

    @Test
    void tightensExistingConfigurationAndPreservesSettings() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path directory = Files.createDirectory(temp.resolve("config"));
        Path path =
                Files.writeString(
                        directory.resolve("expertbridge-server.properties"),
                        "identity.server-id=creative\nproxy.enabled=false\n");
        Files.setPosixFilePermissions(
                path,
                Set.of(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.GROUP_READ,
                        PosixFilePermission.OTHERS_READ));
        var config = new Properties();

        NativeServerConfig.load(config, path);

        assertEquals("creative", config.getProperty("identity.server-id"));
        assertEquals(FILE_PERMISSIONS, Files.getPosixFilePermissions(path));
    }

    @Test
    void rejectsLinkedConfigurationBeforeLoadingSecret() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path directory = Files.createDirectory(temp.resolve("config"));
        Path outside =
                Files.writeString(
                        temp.resolve("outside.properties"),
                        "proxy.enabled=true\nproxy.shared-secret=exposed\n");
        Files.createSymbolicLink(
                directory.resolve("expertbridge-server.properties"), outside);
        var config = new Properties();

        var error =
                assertThrows(
                        UncheckedIOException.class,
                        () ->
                                NativeServerConfig.load(
                                        config,
                                        directory.resolve("expertbridge-server.properties")));

        assertTrue(error.getCause().getMessage().contains("regular file, not a link"));
        assertEquals("", config.getProperty("proxy.shared-secret"));
    }

    private static boolean supportsPosix(Path path) {
        return Files.getFileAttributeView(path, PosixFileAttributeView.class) != null;
    }
}
