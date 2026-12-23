package dev.expertbridge.core;

import dev.expertbridge.api.VisualMesh;
import java.io.IOException;
import java.nio.ByteBuffer;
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
    private static final int HEADER_BYTES = Integer.BYTES + IV_BYTES;
    private static final int MAX_ENTRY_BYTES = 8 * 1024 * 1024;
    private static final int MAX_STORED_BYTES = MAX_ENTRY_BYTES + 64;
    private static final long MAX_DISK_BYTES = 64L * 1024 * 1024;
    private static final int MAX_DISK_ENTRIES = 900, MAX_SCOPES = 64;
    private static final String STORAGE_PURPOSE = "encrypted resource cache";
    private final Path directory;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public EncryptedMeshCache(Path directory, Path keyFile) throws IOException {
        keyFile = Objects.requireNonNull(keyFile).toAbsolutePath().normalize();
        Path keyDirectory = keyFile.getParent();
        if (keyDirectory == null) throw new IOException("Cache key has no parent directory");
        OwnerOnlyFile.prepareDirectory(keyDirectory, STORAGE_PURPOSE);
        this.directory = OwnerOnlyFile.prepareDirectory(directory, STORAGE_PURPOSE);
        byte[] material = new byte[KEY_BYTES];
        try {
            if (Files.exists(keyFile, LinkOption.NOFOLLOW_LINKS)) readKey(keyFile, material);
            else {
                random.nextBytes(material);
                try {
                    byte[] generated = material;
                    OwnerOnlyFile.create(
                            keyFile, STORAGE_PURPOSE, output -> output.write(generated));
                } catch (FileAlreadyExistsException existing) {
                    Arrays.fill(material, (byte) 0);
                    readKey(keyFile, material);
                }
            }
            key = new SecretKeySpec(material, "AES");
        } finally {
            Arrays.fill(material, (byte) 0);
        }
        secureExistingArtifacts();
        trim();
    }

    private static void readKey(Path keyFile, byte[] material) throws IOException {
        OwnerOnlyFile.read(
                keyFile,
                STORAGE_PURPOSE,
                input -> {
                    byte[] stored = input.readNBytes(KEY_BYTES + 1);
                    try {
                        if (stored.length != KEY_BYTES) throw new IOException("Invalid cache key");
                        System.arraycopy(stored, 0, material, 0, KEY_BYTES);
                    } finally {
                        Arrays.fill(stored, (byte) 0);
                    }
                });
    }

    public synchronized void put(VisualMesh.Asset mesh) throws IOException {
        putBytes(VisualMeshCodec.encode(mesh));
    }

    public synchronized void putBytes(byte[] plain) throws IOException {
        putBytesTracked(plain);
    }

    public synchronized Set<String> putBytesTracked(byte[] plain) throws IOException {
        Objects.requireNonNull(plain);
        if (plain.length < 1 || plain.length > MAX_ENTRY_BYTES) throw new IOException("Cache entry size");
        String hash = VisualMeshAssembly.sha256(plain);
        Path target = directory.resolve(hash + ".ebmc");
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && getBytes(hash).isPresent()) return trim();
        byte[] iv = new byte[IV_BYTES]; random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(hash.getBytes(StandardCharsets.US_ASCII));
            byte[] encrypted = cipher.doFinal(plain);
            byte[] header = ByteBuffer.allocate(HEADER_BYTES).putInt(MAGIC).put(iv).array();
            OwnerOnlyFile.replace(target, STORAGE_PURPOSE, output -> {
                output.write(header);
                output.write(encrypted);
            });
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
        OwnerOnlyFile.prepareDirectory(scoped.getParent(), STORAGE_PURPOSE);
        OwnerOnlyFile.prepareDirectory(scoped, STORAGE_PURPOSE);
        Path reference = scoped.resolve(hash + ".ref");
        try {
            OwnerOnlyFile.create(reference, STORAGE_PURPOSE, output -> {});
        } catch (FileAlreadyExistsException existing) {
            OwnerOnlyFile.secure(reference, STORAGE_PURPOSE);
        }
        return evicted;
    }

    private Set<String> trim() throws IOException {
        var owned = cacheFiles().stream()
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
                deleteReference(scope.resolve(hash + ".ref"));
        return Set.copyOf(evicted);
    }

    private List<Path> cacheFiles() throws IOException {
        List<Path> entries;
        try (var files = Files.list(directory)) {
            entries = files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.ebmc"))
                    .toList();
        }
        for (Path entry : entries) OwnerOnlyFile.secure(entry, STORAGE_PURPOSE);
        return entries;
    }

    private List<Path> scopes() throws IOException {
        Path root = directory.resolve("scopes");
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return List.of();
        OwnerOnlyFile.prepareDirectory(root, STORAGE_PURPOSE);
        List<Path> scopes;
        try (var files = Files.list(root)) {
            scopes = files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}"))
                    .toList();
        }
        for (Path scope : scopes) OwnerOnlyFile.prepareDirectory(scope, STORAGE_PURPOSE);
        return scopes;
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
        return cacheFiles().stream().map(p -> p.getFileName().toString())
                .map(n -> n.substring(0, 64)).sorted().toList();
    }

    /** Returns only content explicitly cached for this origin-plus-network trust scope. */
    public synchronized List<String> hashes(String scope) throws IOException {
        Path scoped = scopeDirectory(scope);
        if (!Files.exists(scoped, LinkOption.NOFOLLOW_LINKS)) return List.of();
        OwnerOnlyFile.prepareDirectory(scoped, STORAGE_PURPOSE);
        return referenceFiles(scoped).stream().map(p -> p.getFileName().toString())
                .map(n -> n.substring(0, 64))
                .filter(hash -> Files.isRegularFile(
                        directory.resolve(hash + ".ebmc"), LinkOption.NOFOLLOW_LINKS))
                .sorted().toList();
    }

    public synchronized void clearScope(String scope) throws IOException {
        clearScopeDirectory(scopeDirectory(scope));
    }

    private void clearScopeDirectory(Path scoped) throws IOException {
        if (!Files.exists(scoped, LinkOption.NOFOLLOW_LINKS)) return;
        OwnerOnlyFile.prepareDirectory(scoped, STORAGE_PURPOSE);
        for (Path file : referenceFiles(scoped)) Files.deleteIfExists(file);
        try { Files.deleteIfExists(scoped); }
        catch (DirectoryNotEmptyException ignored) { }
    }

    private List<Path> referenceFiles(Path scoped) throws IOException {
        List<Path> references;
        try (var files = Files.list(scoped)) {
            references = files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.ref"))
                    .toList();
        }
        for (Path reference : references) OwnerOnlyFile.secure(reference, STORAGE_PURPOSE);
        return references;
    }

    private static void deleteReference(Path reference) throws IOException {
        if (!Files.exists(reference, LinkOption.NOFOLLOW_LINKS)) return;
        OwnerOnlyFile.secure(reference, STORAGE_PURPOSE);
        Files.deleteIfExists(reference);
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
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        byte[][] stored = new byte[1][];
        OwnerOnlyFile.read(
                file,
                STORAGE_PURPOSE,
                input -> stored[0] = input.readNBytes(MAX_STORED_BYTES + 1));
        byte[] record = stored[0];
        if (record.length < HEADER_BYTES + 16 || record.length > MAX_STORED_BYTES)
            return Optional.empty();
        try {
            if (ByteBuffer.wrap(record).getInt() != MAGIC) return Optional.empty();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, record, Integer.BYTES, IV_BYTES));
            cipher.updateAAD(hash.getBytes(StandardCharsets.US_ASCII));
            byte[] plain = cipher.doFinal(record, HEADER_BYTES, record.length - HEADER_BYTES);
            if (!hash.equals(VisualMeshAssembly.sha256(plain))) return Optional.empty();
            return Optional.of(plain);
        } catch (GeneralSecurityException | IllegalArgumentException ex) { return Optional.empty(); }
    }

    private void secureExistingArtifacts() throws IOException {
        cacheFiles();
        List<Path> temporary;
        try (var files = Files.list(directory)) {
            temporary = files.filter(p -> {
                String name = p.getFileName().toString();
                return (name.startsWith("mesh-") || name.startsWith(".expertbridge-"))
                        && name.endsWith(".tmp");
            }).toList();
        }
        for (Path file : temporary) OwnerOnlyFile.secure(file, STORAGE_PURPOSE);
        for (Path scope : scopes()) referenceFiles(scope);
    }
}
