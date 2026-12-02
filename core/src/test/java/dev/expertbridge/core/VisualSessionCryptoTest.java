package dev.expertbridge.core;

import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualSessionCryptoTest {
    @Test void peersExchangeAndRejectModificationReplayAndWrongEpoch() throws Exception {
        var client=new VisualSessionCrypto();var server=new VisualSessionCrypto();
        client.establish(server.publicKey(),42);server.establish(client.publicKey(),42);
        byte[] plain="mesh content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] sealed=server.seal(plain);assertNotEquals(new String(plain),new String(sealed));
        byte[] bad=sealed.clone();bad[bad.length-1]^=1;
        assertThrows(GeneralSecurityException.class,()->client.open(bad));
        assertArrayEquals(plain,client.open(sealed));
        assertThrows(GeneralSecurityException.class,()->client.open(sealed));
        var wrong=new VisualSessionCrypto();wrong.establish(server.publicKey(),43);
        assertThrows(GeneralSecurityException.class,()->wrong.open(server.seal(plain)));
    }
}
