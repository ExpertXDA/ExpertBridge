package dev.expertbridge.velocity;

import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.ModVersion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

final class VelocitySettings {
    private static final String CONFIG_NAME = "config.properties";
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
            Set.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE);
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final Set<AclEntryPermission> ACL_PERMISSIONS =
            Set.copyOf(EnumSet.allOf(AclEntryPermission.class));

    private final Properties values;
    private final String secret;

    private VelocitySettings(Properties values, String secret) {
        this.values = values;
        this.secret = secret;
    }

    Properties values() {
        return values;
    }

    String secret() {
        return secret;
    }

    static VelocitySettings load(Path directory) {
        try {
            directory = directory.toAbsolutePath().normalize();
            UserPrincipal owner = currentUser(directory);
            prepareDirectory(directory, owner);
            Path path = directory.resolve(CONFIG_NAME);
            var config = new Properties();
            config.setProperty("protocol.min", "1");
            config.setProperty("protocol.max", "1");
            config.setProperty("limits.max-manifest-bytes", "65536");
            config.setProperty("client.missing-client-policy", "WARN_AND_FALLBACK");
            config.setProperty("client.warning-once-per-network-session", "true");
            config.setProperty("identity.network-id", "standalone");
            config.setProperty("client.minimum-version", ModVersion.DEFAULT_CLIENT_MINIMUM);
            config.setProperty("protocol.handshake-timeout-ms", "5000");
            config.setProperty("limits.max-actions-per-player", "128");
            config.setProperty("limits.max-input-events-per-second", "40");
            for (var loader : List.of("fabric", "forge", "neoforge"))
                config.setProperty("client.download-links." + loader, "");
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                secure(path, owner, false);
                try (var in =
                        Files.newInputStream(
                                path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    config.load(in);
                }
                secure(path, owner, false);
            } else createConfig(path, owner, config);
            if (!config.getProperty("protocol.min").equals("1")
                    || !config.getProperty("protocol.max").equals("1")
                    || !config.getProperty("client.missing-client-policy")
                            .equals("WARN_AND_FALLBACK"))
                throw new IllegalArgumentException(
                        "Supported protocol: 1; missing-client-policy: WARN_AND_FALLBACK");
            String secret =
                    Objects.requireNonNull(
                            config.getProperty("proxy.shared-secret"),
                            "Configure proxy.shared-secret");
            new InternalWire(secret, "validation");
            return new VelocitySettings(config, secret);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void prepareDirectory(Path directory, UserPrincipal owner) throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                throw refuse(directory, "plugin data path must be a real directory, not a link");
        } else {
            Path parent = directory.getParent();
            if (parent == null)
                throw refuse(directory, "plugin data path has no parent directory");
            Files.createDirectories(parent);
            try {
                Files.createDirectory(directory, creationAttributes(parent, owner, true));
            } catch (IOException | UnsupportedOperationException e) {
                throw refuse(directory, "filesystem cannot create an owner-only directory", e);
            }
        }
        secure(directory, owner, true);
    }

    private static void createConfig(Path path, UserPrincipal owner, Properties config)
            throws IOException {
        try {
            Files.createFile(path, creationAttributes(path.getParent(), owner, false));
        } catch (IOException | UnsupportedOperationException e) {
            throw refuse(path, "filesystem cannot create an owner-only secret file", e);
        }
        try {
            secure(path, owner, false);
            byte[] key = new byte[32];
            new java.security.SecureRandom().nextBytes(key);
            config.setProperty("proxy.shared-secret", Base64.getEncoder().encodeToString(key));
            try (var out =
                    Files.newOutputStream(
                            path,
                            StandardOpenOption.WRITE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            LinkOption.NOFOLLOW_LINKS)) {
                config.store(
                        out,
                        "Copy proxy.shared-secret into trusted backend configs. Never distribute it to clients.");
            }
            secure(path, owner, false);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    private static UserPrincipal currentUser(Path path) throws IOException {
        String name =
                ProcessHandle.current()
                        .info()
                        .user()
                        .filter(user -> !user.isBlank())
                        .orElseThrow(
                                () ->
                                        refuse(
                                                path,
                                                "cannot identify the proxy account that must own the secret"));
        try {
            return path.getFileSystem()
                    .getUserPrincipalLookupService()
                    .lookupPrincipalByName(name);
        } catch (IOException | UnsupportedOperationException e) {
            throw refuse(path, "cannot resolve proxy account " + name, e);
        }
    }

    private static FileAttribute<?>[] creationAttributes(
            Path parent, UserPrincipal owner, boolean directory) throws IOException {
        if (Files.getFileAttributeView(parent, PosixFileAttributeView.class) != null) {
            Set<PosixFilePermission> permissions =
                    directory ? DIRECTORY_PERMISSIONS : FILE_PERMISSIONS;
            return new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(permissions)};
        }
        if (Files.getFileAttributeView(parent, AclFileAttributeView.class) != null)
            return new FileAttribute<?>[] {
                new InitialAttribute<>("acl:acl", List.of(ownerEntry(owner, directory)))
            };
        throw refuse(parent, "filesystem exposes neither POSIX permissions nor ACLs");
    }

    private static void secure(Path path, UserPrincipal owner, boolean directory)
            throws IOException {
        boolean expectedType =
                directory
                        ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                        : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
        if (!expectedType)
            throw refuse(
                    path,
                    directory
                            ? "plugin data path must be a real directory, not a link"
                            : "secret configuration must be a regular file, not a link");

        var posix =
                Files.getFileAttributeView(
                        path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (posix != null) {
            var before = posix.readAttributes();
            if (!before.owner().equals(owner))
                throw refuse(path, "path is not owned by the proxy account");
            Set<PosixFilePermission> expected =
                    directory ? DIRECTORY_PERMISSIONS : FILE_PERMISSIONS;
            try {
                posix.setPermissions(expected);
            } catch (IOException | UnsupportedOperationException e) {
                throw refuse(path, "cannot enforce owner-only POSIX permissions", e);
            }
            var after = posix.readAttributes();
            if (!after.owner().equals(owner) || !after.permissions().equals(expected))
                throw refuse(path, "owner-only POSIX permissions could not be verified");
            return;
        }

        var acl =
                Files.getFileAttributeView(
                        path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl == null)
            throw refuse(path, "filesystem exposes neither POSIX permissions nor ACLs");
        if (!acl.getOwner().equals(owner))
            throw refuse(path, "path is not owned by the proxy account");
        AclEntry expected = ownerEntry(owner, directory);
        try {
            acl.setAcl(List.of(expected));
        } catch (IOException | UnsupportedOperationException e) {
            throw refuse(path, "cannot enforce an owner-only ACL", e);
        }
        if (!acl.getOwner().equals(owner) || !acl.getAcl().equals(List.of(expected)))
            throw refuse(path, "owner-only ACL could not be verified");
    }

    private static AclEntry ownerEntry(UserPrincipal owner, boolean directory) {
        var builder =
                AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(owner)
                        .setPermissions(ACL_PERMISSIONS);
        if (directory)
            builder.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
        return builder.build();
    }

    private static IOException refuse(Path path, String reason) {
        return new IOException("Refusing to use proxy shared secret at " + path + ": " + reason);
    }

    private static IOException refuse(Path path, String reason, Exception cause) {
        return new IOException(
                "Refusing to use proxy shared secret at " + path + ": " + reason, cause);
    }

    private record InitialAttribute<T>(String name, T value) implements FileAttribute<T> {}
}
