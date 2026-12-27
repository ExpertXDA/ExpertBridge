package dev.expertbridge.api;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Transport for one declarative appearance pack per backend session.
 * Prepare once off the tick thread. Register CHANNEL both ways, send frames in order
 * after requested(), and only start scenes once acknowledged() succeeds for this pack.
 * The digest checks transfer integrity. It does not grant permission to mount a pack.
 */
public final class AppearancePack {
    public static final String CHANNEL = "expertbridge:appearance_pack";
    public static final String SCENE = "expertbridge:appearance_scene";
    public static final String ARRIVAL = "expertbridge:appearance_arrival";
    public static final String NOTICE = "expertbridge:appearance_notice";
    public static final String CAMERA = "expertbridge:appearance_camera";
    public static final String INK = "expertbridge:appearance_ink";
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int CHUNK = 28 * 1024;
    private static final int HEADER = 1 + 32 + 4 + 4;
    public static final int MAX_FRAME = CHUNK + HEADER;
    private final byte[] digest;
    private final List<byte[]> frames;

    public AppearancePack(byte[] zip) {
        if (zip.length == 0 || zip.length > MAX_BYTES) throw new IllegalArgumentException("appearance pack size");
        digest = hash(zip);
        var out = new ArrayList<byte[]>();
        for (int offset = 0; offset < zip.length; offset += CHUNK) {
            int size = Math.min(CHUNK, zip.length - offset);
            out.add(ByteBuffer.allocate(HEADER + size).put((byte) 1).put(digest)
                    .putInt(zip.length).putInt(offset).put(zip, offset, size).array());
        }
        frames = List.copyOf(out);
    }

    public static byte[] request() { return new byte[]{1}; }
    public static boolean requested(byte[] bytes) { return bytes.length == 1 && bytes[0] == 1; }
    /** Reusable transport buffers, to be treated as read-only by the caller. */
    public List<byte[]> frames() { return frames; }
    public static byte[] ready(byte[] zip) {
        return ByteBuffer.allocate(33).put((byte) 2).put(hash(zip)).array();
    }
    public boolean acknowledged(byte[] bytes) {
        return bytes.length == 33 && bytes[0] == 2 && Arrays.equals(bytes, 1, 33, digest, 0, 32);
    }
    private static byte[] hash(byte[] zip) {
        try { return MessageDigest.getInstance("SHA-256").digest(zip); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    /** One bounded, ordered download. Discard the receiver on a backend or consent change. */
    public static final class Receiver {
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();
        private int total;
        private byte[] digest;
        private boolean finished;

        public Optional<byte[]> accept(byte[] frame) {
            if (finished || frame.length <= HEADER || frame.length > MAX_FRAME) throw invalid();
            var in = ByteBuffer.wrap(frame);
            if (in.get() != 1) throw invalid();
            var expected = new byte[32];
            in.get(expected);
            int size = in.getInt(), offset = in.getInt();
            if (size < 1 || size > MAX_BYTES || offset != data.size()
                    || in.remaining() != Math.min(CHUNK, size - offset)) throw invalid();
            if (offset == 0) {
                total = size;
                digest = expected;
            } else if (total != size || !Arrays.equals(expected, digest)) throw invalid();
            data.write(frame, HEADER, in.remaining());
            if (data.size() < total) return Optional.empty();
            finished = true;
            var zip = data.toByteArray();
            if (!Arrays.equals(hash(zip), digest)) throw invalid();
            return Optional.of(zip);
        }

        private IllegalArgumentException invalid() {
            finished = true;
            return new IllegalArgumentException("Invalid appearance transfer");
        }
    }
}
