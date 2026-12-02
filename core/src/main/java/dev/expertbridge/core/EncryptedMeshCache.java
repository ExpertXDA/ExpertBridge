package dev.expertbridge.core;

import dev.expertbridge.api.VisualMesh;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Local encrypted content-addressed cache. The client owner can access its key. */
public final class EncryptedMeshCache {
    private static final int MAGIC = 0x45424d31, IV_BYTES = 12, KEY_BYTES = 32;
    private static final long MAX_DISK_BYTES = 64L * 1024 * 1024;
    private static final int MAX_DISK_ENTRIES = 900, MAX_SCOPES = 64;
    private final Path directory;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public EncryptedMeshCache(Path directory, Path keyFile) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory);
        Files.createDirectories(keyFile.getParent());
        byte[] material;
        try {
            material = new byte[KEY_BYTES]; random.nextBytes(material);
            Files.write(keyFile, material, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException existing) { material = Files.readAllBytes(keyFile); }
        if (material.length != KEY_BYTES) throw new IOException("Invalid cache key");
        key = new SecretKeySpec(material, "AES");
        Arrays.fill(material, (byte) 0);
        trim();
    }

    public synchronized void put(VisualMesh.Asset mesh) throws IOException {
        putBytes(VisualMeshCodec.encode(mesh));
    }

    public synchronized void putBytes(byte[] plain) throws IOException {
        putBytesTracked(plain);
    }

    public synchronized Set<String> putBytesTracked(byte[] plain) throws IOException {
        Objects.requireNonNull(plain);
        if (plain.length < 1 || plain.length > 8 * 1024 * 1024) throw new IOException("Cache entry size");
        String hash = VisualMeshAssembly.sha256(plain);
        Path target = directory.resolve(hash + ".ebmc");
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && getBytes(hash).isPresent()) return trim();
        byte[] iv = new byte[IV_BYTES]; random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(hash.getBytes(StandardCharsets.US_ASCII));
            byte[] encrypted = cipher.doFinal(plain);
            var buffer = java.nio.ByteBuffer.allocate(4 + IV_BYTES + encrypted.length);
            buffer.putInt(MAGIC).put(iv).put(encrypted);
            Path temp = Files.createTempFile(directory, "mesh-", ".tmp");
            try {
                Files.write(temp, buffer.array(), StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException ex) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temp); }
            return trim();
        } catch (GeneralSecurityException ex) { throw new IOException("Cannot encrypt mesh cache", ex); }
    }

    /** Adds a trust-scope reference while retaining one local content-addressed byte store. */
    public synchronized void putBytes(String scope, byte[] plain) throws IOException {
        putScopedBytes(scope, plain);
    }

    public synchronized Set<String> putScopedBytes(String scope, byte[] plain) throws IOException {
        Path scoped = scopeDirectory(scope);
        Set<String> evicted = putBytesTracked(plain);
        String hash = VisualMeshAssembly.sha256(plain);
        if (evicted.contains(hash)) return evicted;
        if (!Files.isDirectory(scoped, LinkOption.NOFOLLOW_LINKS)) trimScopes(scoped);
        Files.createDirectories(scoped);
        try {
            Files.write(scoped.resolve(hash + ".ref"), new byte[0],
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException ignored) { }
        return evicted;
    }

    private Set<String> trim() throws IOException {
        try (var files = Files.list(directory)) {
            var owned = files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.ebmc"))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparingLong(EncryptedMeshCache::modified)).toList();
            long total = 0;
            int count = owned.size();
            for (Path file : owned) total += Files.size(file);
            var evicted = new LinkedHashSet<String>();
            for (Path file : owned) {
                if (total <= MAX_DISK_BYTES && count <= MAX_DISK_ENTRIES) break;
                long size = Files.size(file);
                if (Files.deleteIfExists(file)) {
                    total -= size;
                    count--;
                    evicted.add(file.getFileName().toString().substring(0, 64));
                }
            }
            if (!evicted.isEmpty())
                for (Path scope : scopes()) for (String hash : evicted)
                    Files.deleteIfExists(scope.resolve(hash + ".ref"));
            return Set.copyOf(evicted);
        }
    }

    private List<Path> scopes() throws IOException {
        Path root = directory.resolve("scopes");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return List.of();
        try (var files = Files.list(root)) {
            return files.filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}")).toList();
        }
    }

    private void trimScopes(Path keep) throws IOException {
        var candidates = scopes().stream().filter(scope -> !scope.equals(keep))
                .sorted(Comparator.comparingLong(EncryptedMeshCache::modified)).toList();
        for (int i = 0; i <= candidates.size() - MAX_SCOPES; i++) clearScopeDirectory(candidates.get(i));
    }

    private static long modified(Path file) {
        try { return Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toMillis(); }
        catch (IOException missing) { return Long.MIN_VALUE; }
    }

    public synchronized Optional<VisualMesh.Asset> get(String hash) throws IOException {
        var bytes = getBytes(hash);
        if (bytes.isEmpty()) return Optional.empty();
        try { return Optional.of(VisualMeshCodec.decode(bytes.get())); }
        catch (IllegalArgumentException ex) { return Optional.empty(); }
    }

    public synchronized List<String> hashes() throws IOException {
        try (var files = Files.list(directory)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(n -> n.matches("[0-9a-f]{64}\\.ebmc"))
                    .map(n -> n.substring(0, 64)).sorted().toList();
        }
    }

    /** Returns only content explicitly cached for this origin-plus-network trust scope. */
    public synchronized List<String> hashes(String scope) throws IOException {
        Path scoped = scopeDirectory(scope);
        if (!Files.isDirectory(scoped, LinkOption.NOFOLLOW_LINKS)) return List.of();
        try (var files = Files.list(scoped)) {
            return files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.matches("[0-9a-f]{64}\\.ref"))
                    .map(n -> n.substring(0, 64))
                    .filter(hash -> Files.isRegularFile(directory.resolve(hash + ".ebmc")))
                    .sorted().toList();
        }
    }

    public synchronized void clearScope(String scope) throws IOException {
        clearScopeDirectory(scopeDirectory(scope));
    }

    private void clearScopeDirectory(Path scoped) throws IOException {
        if (!Files.isDirectory(scoped, LinkOption.NOFOLLOW_LINKS)) return;
        try (var files = Files.list(scoped)) {
            for (Path file : files.filter(Files::isRegularFile).toList())
                if (file.getFileName().toString().matches("[0-9a-f]{64}\\.ref"))
                    Files.deleteIfExists(file);
        }
        try { Files.deleteIfExists(scoped); }
        catch (DirectoryNotEmptyException ignored) { }
    }

    private Path scopeDirectory(String scope) throws IOException {
        Objects.requireNonNull(scope);
        byte[] encoded = scope.getBytes(StandardCharsets.UTF_8);
        if (encoded.length < 1 || encoded.length > 1024) throw new IOException("Cache scope");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getEncoded(), "HmacSHA256"));
            return directory.resolve("scopes").resolve(HexFormat.of().formatHex(mac.doFinal(encoded)));
        } catch (GeneralSecurityException ex) { throw new IOException("Cannot index cache scope", ex); }
    }

    public synchronized Optional<byte[]> getBytes(String hash) throws IOException {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) return Optional.empty();
        Path file = directory.resolve(hash + ".ebmc");
        if (!Files.isRegularFile(file)) return Optional.empty();
        long size = Files.size(file);
        if (size < 4 + IV_BYTES + 16 || size > 8 * 1024 * 1024 + 64) return Optional.empty();
        try {
            var buffer = java.nio.ByteBuffer.wrap(Files.readAllBytes(file));
            if (buffer.getInt() != MAGIC) return Optional.empty();
            byte[] iv = new byte[IV_BYTES]; buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()]; buffer.get(encrypted);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(hash.getBytes(StandardCharsets.US_ASCII));
            byte[] plain = cipher.doFinal(encrypted);
            if (!hash.equals(VisualMeshAssembly.sha256(plain))) return Optional.empty();
            return Optional.of(plain);
        } catch (GeneralSecurityException | IllegalArgumentException ex) { return Optional.empty(); }
    }
}
