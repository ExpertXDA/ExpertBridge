package dev.expertbridge.core;

import dev.expertbridge.api.VisualMesh;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Local encrypted content-addressed cache. The client owner can access its key. */
public final class EncryptedMeshCache {
    private static final int MAGIC = 0x45424d31, IV_BYTES = 12, KEY_BYTES = 32;
    private static final long MAX_DISK_BYTES = 64L * 1024 * 1024;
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
    }

    public synchronized void put(VisualMesh.Asset mesh) throws IOException {
        putBytes(VisualMeshCodec.encode(mesh));
    }

    public synchronized void putBytes(byte[] plain) throws IOException {
        Objects.requireNonNull(plain);
        if (plain.length < 1 || plain.length > 8 * 1024 * 1024) throw new IOException("Cache entry size");
        String hash = VisualMeshAssembly.sha256(plain);
        Path target = directory.resolve(hash + ".ebmc");
        if (Files.isRegularFile(target) && getBytes(hash).isPresent()) return;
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
            trim();
        } catch (GeneralSecurityException ex) { throw new IOException("Cannot encrypt mesh cache", ex); }
    }

    private void trim() throws IOException {
        try (var files = Files.list(directory)) {
            var owned = files.filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.ebmc"))
                    .filter(Files::isRegularFile).sorted(Comparator.comparingLong(p -> {
                        try { return Files.getLastModifiedTime(p).toMillis(); }
                        catch (IOException e) { return Long.MIN_VALUE; }
                    })).toList();
            long total = 0;
            for (Path file : owned) total += Files.size(file);
            for (Path file : owned) {
                if (total <= MAX_DISK_BYTES) break;
                long size = Files.size(file);
                Files.deleteIfExists(file);
                total -= size;
            }
        }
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
