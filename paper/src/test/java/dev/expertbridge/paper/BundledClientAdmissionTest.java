package dev.expertbridge.paper;

import dev.expertbridge.api.ClientState;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.ModVersion;
import dev.expertbridge.core.Wire;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BundledClientAdmissionTest {
    @Test
    void shippedServerAdmitsItsMatchingClientWithFreshConfiguration() throws Exception {
        String minimum = scalar("/config.yml", "^  minimum-version:");
        String version = scalar("/plugin.yml", "^version:");
        assertEquals(ModVersion.DEFAULT_CLIENT_MINIMUM, minimum);
        var server = new BridgeServer("test", "paper", minimum, 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID player, byte[] payload) { assertNotNull(Wire.decode(payload)); }
                    public void warn(UUID player, ClientState state) { fail("Matching client rejected: " + state); }
                }, () -> 0L, error -> { throw error; });
        UUID player = UUID.randomUUID();
        server.connect(player);
        server.receive(player, Wire.encode(new Wire.Hello(Wire.PROTOCOL, version)));
        assertEquals(ClientState.CONSENT_PENDING, server.state(player));
    }

    private static String scalar(String name, String key) throws Exception {
        try (var stream = BundledClientAdmissionTest.class.getResourceAsStream(name)) {
            assertNotNull(stream, name);
            var matcher = Pattern.compile(key + "\\s*['\"]?([0-9A-Za-z.+_-]+)['\"]?\\s*$",
                    Pattern.MULTILINE).matcher(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            assertTrue(matcher.find(), name + " " + key);
            return matcher.group(1);
        }
    }
}
