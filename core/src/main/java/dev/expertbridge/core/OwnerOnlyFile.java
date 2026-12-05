package dev.expertbridge.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Owner-only, no-follow access for files that contain reusable secrets. */
public final class OwnerOnlyFile {
    private static final Path LINUX_THREAD_STATUS = Path.of("/proc/thread-self/status");
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
            Set.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE);
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final Set<AclEntryPermission> ACL_PERMISSIONS =
            Set.copyOf(EnumSet.allOf(AclEntryPermission.class));

    private OwnerOnlyFile() {}

    @FunctionalInterface
    public interface IOConsumer<T> {
        void accept(T value) throws IOException;
    }

    /** Creates or tightens a dedicated secret directory and returns its normalized path. */
    public static Path prepareDirectory(Path directory, String purpose) throws IOException {
        directory = normalize(directory);
        purpose = Objects.requireNonNull(purpose, "purpose");
        ServiceAccount owner = currentUser(directory, purpose);
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                throw refuse(
                        directory, purpose, "secret directory must be a real directory, not a link");
        } else {
            Path parent = directory.getParent();
            if (parent == null) throw refuse(directory, purpose, "secret directory has no parent");
            Files.createDirectories(parent);
            try {
                Files.createDirectory(directory, creationAttributes(parent, owner, true, purpose));
            } catch (IOException | UnsupportedOperationException error) {
                throw refuse(
                        directory,
                        purpose,
                        "filesystem cannot create an owner-only directory",
                        error);
            }
        }
        secure(directory, owner, true, purpose);
        return directory;
    }

    /** Reads an existing owner-only regular file without following its final path component. */
    public static void read(Path path, String purpose, IOConsumer<InputStream> reader)
            throws IOException {
        path = normalize(path);
        purpose = Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(reader, "reader");
        ServiceAccount owner = currentUser(path, purpose);
        secure(path, owner, false, purpose);

        SeekableByteChannel channel;
        try {
            Set<OpenOption> options =
                    Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
            channel = Files.newByteChannel(path, options);
        } catch (IOException | UnsupportedOperationException error) {
            throw refuse(path, purpose, "cannot open the file without following links", error);
        }
        try (channel) {
            reader.accept(Channels.newInputStream(channel));
        }
        secure(path, owner, false, purpose);
    }

    /** Atomically creates and writes an owner-only regular file, deleting partial output. */
    public static void create(Path path, String purpose, IOConsumer<OutputStream> writer)
            throws IOException {
        path = normalize(path);
        purpose = Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(writer, "writer");
        Path parent = path.getParent();
        if (parent == null) throw refuse(path, purpose, "secret file has no parent directory");
        ServiceAccount owner = currentUser(path, purpose);

        SeekableByteChannel channel;
        try {
            Set<OpenOption> options =
                    Set.of(
                            StandardOpenOption.CREATE_NEW,
                            StandardOpenOption.WRITE,
                            LinkOption.NOFOLLOW_LINKS);
            channel =
                    Files.newByteChannel(
                            path, options, creationAttributes(parent, owner, false, purpose));
        } catch (FileAlreadyExistsException error) {
            throw error;
        } catch (IOException | UnsupportedOperationException error) {
            throw refuse(
                    path, purpose, "filesystem cannot create an owner-only secret file", error);
        }

        try {
            try (channel) {
                secure(path, owner, false, purpose);
                writer.accept(Channels.newOutputStream(channel));
            }
            secure(path, owner, false, purpose);
        } catch (IOException | RuntimeException error) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    /** Atomically replaces a file through an owner-only temporary file in the same directory. */
    public static void replace(Path path, String purpose, IOConsumer<OutputStream> writer)
            throws IOException {
        path = normalize(path);
        purpose = Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(writer, "writer");
        Path parent = path.getParent();
        if (parent == null) throw refuse(path, purpose, "secret file has no parent directory");
        ServiceAccount owner = currentUser(path, purpose);

        Path temporary;
        try {
            temporary =
                    Files.createTempFile(
                            parent,
                            ".expertbridge-",
                            ".tmp",
                            creationAttributes(parent, owner, false, purpose));
        } catch (IOException | UnsupportedOperationException error) {
            throw refuse(
                    path,
                    purpose,
                    "filesystem cannot create an owner-only replacement file",
                    error);
        }

        boolean replaced = false;
        try {
            secure(temporary, owner, false, purpose);
            Set<OpenOption> options =
                    Set.of(
                            StandardOpenOption.WRITE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            LinkOption.NOFOLLOW_LINKS);
            try (var channel = Files.newByteChannel(temporary, options)) {
                writer.accept(Channels.newOutputStream(channel));
            }
            secure(temporary, owner, false, purpose);
            try {
                Files.move(
                        temporary,
                        path,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            replaced = true;
            secure(path, owner, false, purpose);
        } catch (IOException | RuntimeException error) {
            if (replaced) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
        Files.deleteIfExists(temporary);
    }

    /** Tightens and verifies an existing owner-owned regular file. */
    public static Path secure(Path path, String purpose) throws IOException {
        path = normalize(path);
        purpose = Objects.requireNonNull(purpose, "purpose");
        secure(path, currentUser(path, purpose), false, purpose);
        return path;
    }

    private static Path normalize(Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    private static ServiceAccount currentUser(Path path, String purpose) throws IOException {
        if ("Linux".equals(System.getProperty("os.name"))) {
            try {
                return new ServiceAccount(null, linuxEffectiveUid());
            } catch (IOException | UnsupportedOperationException error) {
                throw refuse(path, purpose, "cannot identify the service account's numeric UID", error);
            }
        }
        String name =
                ProcessHandle.current()
                        .info()
                        .user()
                        .filter(user -> !user.isBlank())
                        .orElseThrow(
                                () ->
                                        refuse(
                                                path,
                                                purpose,
                                                "cannot identify the service account that must own"
                                                        + " the secret"));
        try {
            var principal = path.getFileSystem()
                    .getUserPrincipalLookupService()
                    .lookupPrincipalByName(name);
            return new ServiceAccount(principal, null);
        } catch (IOException | UnsupportedOperationException error) {
            throw refuse(path, purpose, "cannot resolve service account " + name, error);
        }
    }

    private static int linuxEffectiveUid() throws IOException {
        if (!"proc".equals(Files.getFileStore(LINUX_THREAD_STATUS).type())) {
            throw new IOException("Thread status is not on procfs");
        }
        for (String line : Files.readAllLines(LINUX_THREAD_STATUS, StandardCharsets.ISO_8859_1)) {
            if (!line.startsWith("Uid:")) continue;
            // Linux reports the real, effective, saved and filesystem UIDs in this order.
            String[] ids = line.substring(4).trim().split("\\s+");
            if (ids.length != 4) break;
            try {
                int effectiveUid = Integer.parseUnsignedInt(ids[1]);
                int filesystemUid = Integer.parseUnsignedInt(ids[3]);
                if (effectiveUid == filesystemUid && effectiveUid != -1) return effectiveUid;
            } catch (NumberFormatException error) {
                throw new IOException("Invalid numeric UID in procfs thread status", error);
            }
            break;
        }
        throw new IOException("Cannot verify matching effective and filesystem UIDs");
    }

    private static FileAttribute<?>[] creationAttributes(
            Path parent, ServiceAccount owner, boolean directory, String purpose)
            throws IOException {
        if (Files.getFileAttributeView(parent, PosixFileAttributeView.class) != null) {
            Set<PosixFilePermission> permissions =
                    directory ? DIRECTORY_PERMISSIONS : FILE_PERMISSIONS;
            return new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(permissions)};
        }
        if (owner.principal() != null
                && Files.getFileAttributeView(parent, AclFileAttributeView.class) != null)
            return new FileAttribute<?>[] {
                new InitialAttribute<>("acl:acl", List.of(ownerEntry(owner.principal(), directory)))
            };
        throw refuse(parent, purpose, "filesystem exposes neither POSIX permissions nor ACLs");
    }

    private static void secure(
            Path path, ServiceAccount account, boolean directory, String purpose) throws IOException {
        boolean expectedType =
                directory
                        ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                        : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
        if (!expectedType)
            throw refuse(
                    path,
                    purpose,
                    directory
                            ? "secret directory must be a real directory, not a link"
                            : "secret configuration must be a regular file, not a link");

        var posix =
                Files.getFileAttributeView(
                        path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (posix != null) {
            verifyPosix(path, posix, account, directory, purpose, null);
            Set<PosixFilePermission> expected =
                    directory ? DIRECTORY_PERMISSIONS : FILE_PERMISSIONS;
            try {
                posix.setPermissions(expected);
            } catch (IOException | UnsupportedOperationException error) {
                throw refuse(
                        path, purpose, "cannot enforce owner-only POSIX permissions", error);
            }
            verifyPosix(path, posix, account, directory, purpose, expected);
            return;
        }

        var acl =
                Files.getFileAttributeView(
                        path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        var owner = account.principal();
        if (acl == null || owner == null)
            throw refuse(
                    path, purpose, "filesystem exposes neither POSIX permissions nor ACLs");
        if (!acl.getOwner().equals(owner))
            throw refuse(path, purpose, "path is not owned by the service account");
        AclEntry expected = ownerEntry(owner, directory);
        try {
            acl.setAcl(List.of(expected));
        } catch (IOException | UnsupportedOperationException error) {
            throw refuse(path, purpose, "cannot enforce an owner-only ACL", error);
        }
        if (!acl.getOwner().equals(owner) || !acl.getAcl().equals(List.of(expected)))
            throw refuse(path, purpose, "owner-only ACL could not be verified");
    }

    private static void verifyPosix(
            Path path,
            PosixFileAttributeView posix,
            ServiceAccount owner,
            boolean directory,
            String purpose,
            Set<PosixFilePermission> expectedPermissions)
            throws IOException {
        boolean owned;
        Object permissions;
        if (owner.uid() != null) {
            // Check numeric ownership, file type and mode from the same no-follow stat.
            var attributes = Files.readAttributes(
                    path, "unix:uid,permissions,isDirectory,isRegularFile", LinkOption.NOFOLLOW_LINKS);
            var expectedType = attributes.get(directory ? "isDirectory" : "isRegularFile");
            owned = Boolean.TRUE.equals(expectedType) && owner.uid().equals(attributes.get("uid"));
            permissions = attributes.get("permissions");
        } else {
            var attributes = posix.readAttributes();
            owned = attributes.owner().equals(owner.principal());
            permissions = attributes.permissions();
        }
        if (!owned) throw refuse(path, purpose, "path is not owned by the service account");
        if (expectedPermissions != null && !expectedPermissions.equals(permissions))
            throw refuse(path, purpose, "owner-only POSIX permissions could not be verified");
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

    private static IOException refuse(Path path, String purpose, String reason) {
        return new IOException("Refusing to use " + purpose + " at " + path + ": " + reason);
    }

    private static IOException refuse(
            Path path, String purpose, String reason, Exception cause) {
        return new IOException(
                "Refusing to use " + purpose + " at " + path + ": " + reason, cause);
    }

    private record InitialAttribute<T>(String name, T value) implements FileAttribute<T> {}

    private record ServiceAccount(UserPrincipal principal, Integer uid) {}
}
