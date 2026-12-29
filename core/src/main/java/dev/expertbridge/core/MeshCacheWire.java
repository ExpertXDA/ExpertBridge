package dev.expertbridge.core;

import java.io.*;
import java.util.*;

/** Compact digest inventory, transported only inside an authenticated session. */
public final class MeshCacheWire {
    private MeshCacheWire() {}
    private static final java.util.regex.Pattern DIGEST = java.util.regex.Pattern.compile("[0-9a-f]{64}");

    static boolean validDigest(String hash) {
        return hash != null && DIGEST.matcher(hash).matches();
    }
    public static byte[] encode(Collection<String> hashes) {
        if (hashes.size() > 900) throw new IllegalArgumentException("Cache inventory limit");
        try {
            var bytes = new ByteArrayOutputStream(2 + 32 * hashes.size()); var out = new DataOutputStream(bytes);
            out.writeShort(hashes.size());
            for (String hash : hashes) {
                if (!validDigest(hash)) throw new IllegalArgumentException("Invalid digest");
                out.write(HexFormat.of().parseHex(hash));
            }
            return bytes.toByteArray();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    public static List<String> decode(byte[] data) {
        if (data == null || data.length < 2) throw new IllegalArgumentException("Invalid inventory");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(data)); int count = in.readUnsignedShort();
            if (count > 900 || in.available() != count * 32) throw new IllegalArgumentException("Invalid inventory size");
            var hashes = new LinkedHashSet<String>();
            for (int i=0; i<count; i++) hashes.add(HexFormat.of().formatHex(in.readNBytes(32)));
            return List.copyOf(hashes);
        } catch (IOException e) { throw new IllegalArgumentException("Invalid inventory", e); }
    }
}
