package dev.expertbridge.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.zip.ZipInputStream;

/** Immutable, portable resource preparation. This class never accesses platform or viewer state. */
public final class PreparedResourceBundle {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private final byte[] archive;
    private final String hash;
    private final boolean pcm, gui;

    private PreparedResourceBundle(byte[] archive) {
        this.archive = archive;
        try {
            this.hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive));
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        int capabilities = inspect(archive);
        pcm = (capabilities & 1) != 0;
        gui = (capabilities & 2) != 0;
    }

    /**
     * Snapshot, hash and bounded capability inspection; safe on an application-owned worker.
     * The caller must not mutate the array concurrently with this snapshot. This is not client
     * validation, installation, or acknowledgement. Invalid ZIPs conservatively require both capabilities.
     */
    public static PreparedResourceBundle prepare(byte[] archive) {
        Objects.requireNonNull(archive, "archive");
        if (archive.length < 1 || archive.length > MAX_BYTES) throw new IllegalArgumentException("Resource archive size");
        return new PreparedResourceBundle(archive.clone());
    }

    public String hash() { return hash; }
    public int size() { return archive.length; }
    public boolean requiresPcmResources() { return pcm; }
    public boolean requiresGuiResources() { return gui; }
    /** Defensive copy: the immutable handle never exposes its internal storage. */
    public byte[] copyArchive() { return archive.clone(); }
    /** Content comparison without hashing or ZIP inspection, including same-array mutation detection. */
    public boolean matches(byte[] bytes) { return Arrays.equals(archive, bytes); }

    private static int inspect(byte[] archive) {
        if (archive.length < 4 || archive[0] != 'P' || archive[1] != 'K') return 0;
        long total = 0; int entries = 0, capabilities = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 2048 || entry.getName().length() > 256) return 3;
                if (entry.getName().startsWith("media/")) capabilities |= 1;
                if (entry.getName().startsWith("assets/")) capabilities |= 2;
                if (capabilities == 3) return 3;
                for (int n; (n = zip.read(buffer)) != -1;) if ((total += n) > 32L * 1024 * 1024) return 3;
            }
        } catch (IOException invalid) { return 3; }
        return capabilities;
    }
}
