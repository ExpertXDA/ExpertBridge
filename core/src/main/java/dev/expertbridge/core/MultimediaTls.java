package dev.expertbridge.core;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class MultimediaTls {
    private MultimediaTls() { }

    public static SSLContext pinnedClient(byte[] pin) throws GeneralSecurityException {
        if (pin.length != 32) throw new IllegalArgumentException("Invalid certificate fingerprint");
        byte[] expected = pin.clone();
        var context = SSLContext.getInstance("TLSv1.3");
        context.init(null, new TrustManager[] { new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("Client certificate authentication is unavailable");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length != 1) throw new CertificateException("Unexpected certificate chain");
                chain[0].checkValidity();
                if (!MessageDigest.isEqual(expected, fingerprint(chain[0]))) throw new CertificateException("Media certificate mismatch");
            }
        } }, null);
        return context;
    }

    public static byte[] fingerprint(X509Certificate certificate) throws CertificateException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
        } catch (GeneralSecurityException failure) {
            throw new CertificateException("Cannot fingerprint media certificate", failure);
        }
    }
}
