package dev.expertbridge.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Ephemeral encryption with frame integrity. Peer authentication is provided only by the enclosing connection. */
public final class VisualSessionCrypto {
    private static final byte[] INFO = "ExpertBridge visual transport v1".getBytes(StandardCharsets.US_ASCII);
    private final KeyPair pair;
    private final SecureRandom random = new SecureRandom();
    private volatile SecretKeySpec key;
    private final Object sendLock = new Object(), receiveLock = new Object();
    private long sendSequence, receiveSequence;

    public VisualSessionCrypto() {
        try {
            var generator = KeyPairGenerator.getInstance("X25519");
            generator.initialize(NamedParameterSpec.X25519);
            pair = generator.generateKeyPair();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    public byte[] publicKey() { return pair.getPublic().getEncoded().clone(); }

    public void establish(byte[] peerPublic, long epoch) throws GeneralSecurityException {
        if (key != null || peerPublic == null || peerPublic.length > 128) throw new GeneralSecurityException("Invalid key state");
        var factory = KeyFactory.getInstance("X25519");
        var peer = factory.generatePublic(new X509EncodedKeySpec(peerPublic));
        var agreement = KeyAgreement.getInstance("X25519");
        agreement.init(pair.getPrivate()); agreement.doPhase(peer, true);
        byte[] shared = agreement.generateSecret();
        try {
            var hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(ByteBuffer.allocate(8).putLong(epoch).array(), "HmacSHA256"));
            byte[] prk = hmac.doFinal(shared);
            hmac.init(new SecretKeySpec(prk, "HmacSHA256"));
            hmac.update(INFO); hmac.update((byte) 1);
            key = new SecretKeySpec(hmac.doFinal(), "AES");
            Arrays.fill(prk, (byte) 0);
        } finally { Arrays.fill(shared, (byte) 0); }
    }

    public byte[] seal(byte[] plain) throws GeneralSecurityException { synchronized (sendLock) {
        if (key == null || plain == null || plain.length > Wire.MAX_BYTES - 64 || sendSequence == Long.MAX_VALUE)
            throw new GeneralSecurityException("Invalid encrypted frame");
        long sequence = ++sendSequence;
        byte[] nonce = new byte[12]; random.nextBytes(nonce);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(sequence).array());
        byte[] encrypted = cipher.doFinal(plain);
        return ByteBuffer.allocate(8 + nonce.length + encrypted.length).putLong(sequence).put(nonce).put(encrypted).array();
    }}

    public byte[] open(byte[] frame) throws GeneralSecurityException { synchronized (receiveLock) {
        if (key == null || frame == null || frame.length < 36 || frame.length > Wire.MAX_BYTES)
            throw new GeneralSecurityException("Invalid encrypted frame");
        var data = ByteBuffer.wrap(frame); long sequence = data.getLong();
        if (sequence != receiveSequence + 1) throw new GeneralSecurityException("Encrypted frame out of order");
        byte[] nonce = new byte[12]; data.get(nonce); byte[] encrypted = new byte[data.remaining()]; data.get(encrypted);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(sequence).array());
        byte[] plain = cipher.doFinal(encrypted); receiveSequence = sequence; return plain;
    }}
}
