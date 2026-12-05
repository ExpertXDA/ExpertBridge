package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.expertbridge.api.ClientState;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InputCapabilityTest {
    @ParameterizedTest
    @CsvSource({
        "1.0.0,1.0.0,false,false",
        "1.0.0,1.1.0-dev.4,true,false",
        "1.0.0,1.1.0-dev.5,true,true",
        "2.0.0,2.1.0-dev.6,true,true",
        "2.0.0,3.0.0,true,true",
        "2.0.0,4.0.0-dev.1,true,true"
    })
    void directInputFeaturesFollowTheAcceptedReleaseLine(
            String minimum, String version, boolean contexts, boolean wheel) {
        UUID player = UUID.randomUUID();
        List<Wire.Packet> sent = new ArrayList<>();
        var server = new BridgeServer(
                "network", "backend", minimum, 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID recipient, byte[] payload) {
                        sent.add(Wire.decode(payload));
                    }

                    public void warn(UUID recipient, ClientState state) {}
                }, () -> 0L, error -> { throw error; });
        server.connect(player);
        server.receive(player, Wire.encode(new Wire.Hello(
                Wire.PROTOCOL, ModVersion.clientHelloVersion(version))));
        assertEquals(ClientState.CONSENT_PENDING, server.state(player));
        assertFalse(server.input().supportsContexts(player));
        assertFalse(server.input().supportsWheelInput(player));
        long epoch = sent.stream().filter(Wire.Welcome.class::isInstance)
                .map(Wire.Welcome.class::cast).findFirst().orElseThrow().epoch();
        server.receive(player, Wire.encode(new Wire.Consent(epoch, true)));
        long revision = sent.stream().filter(Wire.Manifest.class::isInstance)
                .mapToLong(packet -> ((Wire.Manifest) packet).revision()).max().orElseThrow();
        server.receive(player, Wire.encode(new Wire.Ack(epoch, revision)));

        assertEquals(ClientState.ACTIVE, server.state(player));
        assertEquals(contexts, server.input().supportsContexts(player));
        assertEquals(wheel, server.input().supportsWheelInput(player));
        assertEquals(contexts, sent.stream().anyMatch(Wire.Contexts.class::isInstance));

        server.receive(player, Wire.encode(new Wire.Consent(epoch, false)));
        assertFalse(server.input().supportsContexts(player));
        assertFalse(server.input().supportsWheelInput(player));
    }

    @Test
    void activeProxyBackendReportsWheelForTheAuthenticatedClientVersion() {
        UUID player = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "backend");
        List<InternalWire.Frame> sent = new ArrayList<>();
        var backend = new RemoteApi("backend", secret,
                (recipient, payload) -> sent.add(wire.decode(payload)), error -> { throw error; });
        backend.join(player);
        UUID challenge = sent.getFirst().token();
        byte[] nonce = ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits())
                .putLong(challenge.getLeastSignificantBits()).array();
        backend.receive(player, wire.encode(new InternalWire.Frame(
                InternalWire.SYNC, player, token, 0, nonce)));
        byte[] active = ByteBuffer.allocate(11).put((byte) ClientState.ACTIVE.ordinal())
                .putLong(7).put((byte) 1).put((byte) 0).array();
        backend.receive(player, wire.encode(new InternalWire.Frame(
                InternalWire.STATE, player, token, 1, active)));

        assertTrue(backend.input().supportsContexts(player));
        assertFalse(backend.input().supportsWheelInput(player));
        byte[] hello = Wire.encode(new Wire.Hello(Wire.PROTOCOL, "4.0.0-dev.1"));
        backend.receive(player, wire.encode(new InternalWire.Frame(
                InternalWire.VERSION, player, UUID.randomUUID(), 2, hello)));
        assertFalse(backend.input().supportsWheelInput(player));
        backend.receive(player, wire.encode(new InternalWire.Frame(
                InternalWire.VERSION, player, token, 3, hello)));
        assertTrue(backend.input().supportsWheelInput(player));

        backend.quit(player);
        assertFalse(backend.input().supportsWheelInput(player));
    }
}
