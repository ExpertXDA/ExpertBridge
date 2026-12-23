package dev.expertbridge.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

import javax.crypto.Mac;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Encrypted and authenticated proxy/backend envelope; session token and sequence are checked by the caller. */
public final class InternalWire {
    public static final String CHANNEL = "expertbridge:internal";
    public static final int SYNC = 0,
            MANIFEST = 1,
            INPUT = 2,
            STATE = 3,
            CHALLENGE = 4,
            CONTEXTS = 5,
            VISUAL = 6,
            VERSION = 7,
            UI = 8,
            WORLD = 9,
            RESOURCE_CACHE = 10,
            VISUAL_BATCH = 11;

    /** 42-byte authenticated header, 12-byte nonce and 16-byte GCM tag. */
    public static final int MAX_PAYLOAD = Wire.MAX_BYTES - 70;
    /** Extra bit in STATE's visual boolean byte. Existing readers treat any nonzero byte as true. */
    public static final int STATE_WIDE_RESOURCE_RELAY = 2;
    public static final int STATE_NATIVE_PACK_BATCHES = 4;

    public record Frame(int kind, UUID player, UUID token, long sequence, byte[] payload) {
        public Frame {
            payload = payload.clone();
        }

        public byte[] payload() {
            return payload.clone();
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] key;
    private final String backend;

    public InternalWire(String base64Key, String backend) {
        key = Base64.getDecoder().decode(base64Key);
        if (key.length < 32 || key.length > 64 || backend.isBlank() || backend.length() > 128)
            throw new IllegalArgumentException("Require 32..64 byte shared secret and backend ID");
        Wire.identity(backend);
        this.backend = backend;
    }

    /** Version 2 encrypts the payload; the identity and sequence are authenticated as AAD. */
    public byte[] encode(Frame f) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(2);
            out.writeByte(f.kind);
            out.writeLong(f.player.getMostSignificantBits());
            out.writeLong(f.player.getLeastSignificantBits());
            out.writeLong(f.token.getMostSignificantBits());
            out.writeLong(f.token.getLeastSignificantBits());
            out.writeLong(f.sequence);
            out.flush();
            byte[] header = bytes.toByteArray();
            byte[] nonce = new byte[12]; RANDOM.nextBytes(nonce);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey(), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(header);
            bytes.write(nonce);
            bytes.write(cipher.doFinal(f.payload));
            if (bytes.size() > Wire.MAX_BYTES) throw new IllegalArgumentException("Internal frame too large");
            return bytes.toByteArray();
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Internal encryption failed", e);
        }
    }

    public Frame decode(byte[] bytes) {
        if (bytes.length < 70 || bytes.length > Wire.MAX_BYTES)
            throw new IllegalArgumentException("Invalid internal length");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readUnsignedByte() != 2) throw new IllegalArgumentException("Encrypted internal protocol required");
            int kind = in.readUnsignedByte();
            if (kind > VISUAL_BATCH) throw new IllegalArgumentException("Internal kind");
            var player = new UUID(in.readLong(), in.readLong());
            var token = new UUID(in.readLong(), in.readLong());
            long seq = in.readLong();
            if (seq < 0) throw new IllegalArgumentException("Internal sequence");
            byte[] nonce = in.readNBytes(12);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey(), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(Arrays.copyOf(bytes, 42));
            return new Frame(kind, player, token, seq, cipher.doFinal(in.readAllBytes()));
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalArgumentException("Internal authentication failed", e);
        }
    }

    private SecretKeySpec encryptionKey() throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        m.update("ExpertBridge internal encryption v2".getBytes(StandardCharsets.UTF_8));
        m.update((byte) 0);
        return new SecretKeySpec(m.doFinal(backend.getBytes(StandardCharsets.UTF_8)), "AES");
    }

}
