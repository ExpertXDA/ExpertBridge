package dev.expertbridge.paper;

import dev.expertbridge.core.MultimediaTls;
import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

record PaperMediaCertificate(SSLContext context, byte[] fingerprint) {
    static PaperMediaCertificate generate() throws Exception {
        var keys = KeyPairGenerator.getInstance("EC");
        keys.initialize(256);
        var pair = keys.generateKeyPair();
        var identity = new X500Name("CN=ExpertBridge media");
        var now = Instant.now();
        var serial = new BigInteger(128, new SecureRandom()).setBit(127);
        var signer = new JcaContentSignerBuilder("SHA256withECDSA").build(pair.getPrivate());
        var signed = new JcaX509v3CertificateBuilder(identity, serial, Date.from(now.minus(Duration.ofHours(1))),
                Date.from(now.plus(Duration.ofDays(365))), identity, pair.getPublic()).build(signer);
        var certificate = new JcaX509CertificateConverter().getCertificate(signed);
        var store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry("media", pair.getPrivate(), new char[0], new java.security.cert.Certificate[] { certificate });
        var manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        manager.init(store, new char[0]);
        var context = SSLContext.getInstance("TLSv1.3");
        context.init(manager.getKeyManagers(), null, null);
        return new PaperMediaCertificate(context, MultimediaTls.fingerprint(certificate));
    }
}
