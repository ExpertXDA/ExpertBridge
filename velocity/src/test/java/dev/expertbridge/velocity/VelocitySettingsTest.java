package dev.expertbridge.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VelocitySettingsTest {
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
            Set.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE);
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final String SECRET =
            Base64.getEncoder().encodeToString(new byte[32]);

    @TempDir Path temp;

    @Test
    void createsOwnerOnlyPosixConfigurationAndPersistsSecret() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path directory = temp.resolve("expertbridge");

        VelocitySettings settings = VelocitySettings.load(directory);
        Path config = directory.resolve("config.properties");

        assertEquals(
                DIRECTORY_PERMISSIONS,
                Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS));
        assertEquals(
                FILE_PERMISSIONS,
                Files.getPosixFilePermissions(config, LinkOption.NOFOLLOW_LINKS));
        var persisted = new Properties();
        try (var input = Files.newInputStream(config)) {
            persisted.load(input);
        }
        assertEquals(settings.secret(), persisted.getProperty("proxy.shared-secret"));
    }

    @Test
    void tightensExistingPosixConfigurationAndPreservesSettings() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path directory = Files.createDirectory(temp.resolve("expertbridge"));
        Path config =
                Files.writeString(
                        directory.resolve("config.properties"),
                        "identity.network-id=private-network\nproxy.shared-secret=" + SECRET + "\n");
        Files.setPosixFilePermissions(
                directory, EnumSet.allOf(PosixFilePermission.class));
        Files.setPosixFilePermissions(
                config,
                Set.of(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.GROUP_READ,
                        PosixFilePermission.OTHERS_READ));

        VelocitySettings settings = VelocitySettings.load(directory);

        assertEquals(SECRET, settings.secret());
        assertEquals("private-network", settings.values().getProperty("identity.network-id"));
        assertEquals(DIRECTORY_PERMISSIONS, Files.getPosixFilePermissions(directory));
        assertEquals(FILE_PERMISSIONS, Files.getPosixFilePermissions(config));
    }

    @Test
    void rejectsLinkedAndNonRegularSecretConfigurations() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path directory = Files.createDirectory(temp.resolve("expertbridge"));
        Path outside = Files.writeString(temp.resolve("outside.properties"), "secret");
        Path config = Files.createSymbolicLink(directory.resolve("config.properties"), outside);

        var linked =
                assertThrows(UncheckedIOException.class, () -> VelocitySettings.load(directory));
        assertTrue(linked.getCause().getMessage().contains("regular file, not a link"));
        assertEquals("secret", Files.readString(outside));

        Files.delete(config);
        Files.createDirectory(config);
        var nonRegular =
                assertThrows(UncheckedIOException.class, () -> VelocitySettings.load(directory));
        assertTrue(nonRegular.getCause().getMessage().contains("regular file, not a link"));
    }

    @Test
    void rejectsLinkedPluginDataDirectory() throws Exception {
        assumeTrue(supportsPosix(temp));
        Path target = Files.createDirectory(temp.resolve("target"));
        Path link = Files.createSymbolicLink(temp.resolve("expertbridge"), target);

        var error = assertThrows(UncheckedIOException.class, () -> VelocitySettings.load(link));

        assertTrue(error.getCause().getMessage().contains("real directory, not a link"));
        assertFalse(Files.exists(target.resolve("config.properties")));
    }

    @Test
    void createsOwnerOnlyAclWhenPosixPermissionsAreUnavailable() throws Exception {
        assumeTrue(!supportsPosix(temp));
        assumeTrue(Files.getFileAttributeView(temp, AclFileAttributeView.class) != null);
        Path directory = temp.resolve("expertbridge");

        VelocitySettings.load(directory);

        assertOwnerOnlyAcl(directory);
        assertOwnerOnlyAcl(directory.resolve("config.properties"));
    }

    private static boolean supportsPosix(Path path) {
        return Files.getFileAttributeView(path, PosixFileAttributeView.class) != null;
    }

    private static void assertOwnerOnlyAcl(Path path) throws Exception {
        var view =
                Files.getFileAttributeView(
                        path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        var entries = view.getAcl();
        assertEquals(1, entries.size());
        assertEquals(AclEntryType.ALLOW, entries.getFirst().type());
        assertEquals(view.getOwner(), entries.getFirst().principal());
        assertEquals(
                EnumSet.allOf(AclEntryPermission.class), entries.getFirst().permissions());
    }
}
