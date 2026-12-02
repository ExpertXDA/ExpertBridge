package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.Visuals.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.junit.jupiter.api.Test;

class AtomicVisualGatewayTest {
    @Test void encryptedInternalBatchHonorsExactGcmEnvelopeLimit() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one");
        UUID player = UUID.randomUUID(), token = UUID.randomUUID();
        byte[] max = new byte[InternalWire.MAX_PAYLOAD];
        byte[] encoded = wire.encode(new InternalWire.Frame(InternalWire.VISUAL_BATCH,
                player, token, 1, max));
        assertEquals(Wire.MAX_BYTES, encoded.length);
        assertArrayEquals(max, wire.decode(encoded).payload());
        assertThrows(IllegalArgumentException.class, () -> wire.encode(new InternalWire.Frame(
                InternalWire.VISUAL_BATCH, player, token, 2, new byte[InternalWire.MAX_PAYLOAD + 1])));
    }
    @Test void proxyReceivesOneAuthenticatedBatchContainingPutAndFirstLease() {
        UUID player = UUID.randomUUID(), token = UUID.randomUUID(), id = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one");
        var sent = new ArrayList<InternalWire.Frame>();
        var remote = new RemoteApi("one", secret, (viewer, bytes) -> {
            assertTrue(bytes.length <= Wire.MAX_BYTES);
            sent.add(wire.decode(bytes));
        }, failure -> { throw failure; });
        remote.join(player);
        UUID challenge = sent.getFirst().token();
        byte[] nonce = ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits())
                .putLong(challenge.getLeastSignificantBits()).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.SYNC, player, token, 0, nonce)));
        byte[] state = ByteBuffer.allocate(11).put((byte) ClientState.ACTIVE.ordinal()).putLong(7)
                .put((byte) 0).put((byte) 1).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.STATE, player, token, 1, state)));
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.VERSION, player, token, 2,
                Wire.encode(new Wire.VisualFeatures(7, 13)))));
        var key = new ActionId("example:wave");
        remote.visuals().register(new Asset(key, List.of(new Part("body", "", Bone.INHERIT,
                Kind.MODEL, Transform.IDENTITY, List.of(new Model("minecraft:paper", 1, Vec.ZERO)),
                1, View.ALWAYS, 0, 0))));
        sent.clear(); remote.tick(); // Clear is delivered before the wave is published.
        var wave = new Instance(id, 1, key, Attachment.world("minecraft:overworld", Vec.ZERO),
                Transform.IDENTITY, List.of());
        assertTrue(remote.visuals().put(player, wave));
        assertTrue(remote.visuals().lease(player, List.of(id), 1500));
        sent.clear(); remote.tick();
        var packets = sent.stream().filter(f -> f.kind() == InternalWire.VISUAL_BATCH).toList();
        assertEquals(1, packets.size());
        var batch = (Wire.VisualBatch) Wire.decode(packets.getFirst().payload());
        var frames = batch.frames().stream().map(VisualWire::decode).toList();
        int put = -1;
        for (int i = 0; i < frames.size(); i++) if (frames.get(i).operation() instanceof VisualWire.Put) put = i;
        assertTrue(put >= 0 && put + 1 < frames.size());
        assertEquals(List.of(id), ((VisualWire.Lease) frames.get(put + 1).operation()).instances());
        assertTrue(packets.getFirst().payload().length <= InternalWire.MAX_PAYLOAD);
        // If the transport is interrupted before this one batch arrives, neither the Put nor
        // its Lease is applied; if it arrives, the proxy applies both on the same executor turn.
        var proxy = new ServerVisuals(viewer -> true, (viewer, bytes) -> {}, () -> 1000L);
        proxy.negotiate(player, 7, 13);
        assertEquals(0L, proxy.diagnostics().get("instances"));
        var relay = new BackendVisualRelay(proxy);
        for (var frame : frames) relay.acceptFrame(player, "one", frame);
        assertEquals(1L, proxy.diagnostics().get("instances"));
    }

    @Test void oldVisualProtocolStillUsesSingleInternalFrames() {
        UUID player = UUID.randomUUID(), token = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one"); var sent = new ArrayList<InternalWire.Frame>();
        var remote = new RemoteApi("one", secret, (viewer, bytes) -> sent.add(wire.decode(bytes)),
                failure -> { throw failure; });
        remote.join(player); UUID challenge = sent.getFirst().token();
        byte[] nonce = ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits())
                .putLong(challenge.getLeastSignificantBits()).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.SYNC, player, token, 0, nonce)));
        byte[] state = ByteBuffer.allocate(11).put((byte) ClientState.ACTIVE.ordinal()).putLong(7)
                .put((byte) 0).put((byte) 1).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.STATE, player, token, 1, state)));
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.VERSION, player, token, 2,
                Wire.encode(new Wire.VisualFeatures(7, 10)))));
        sent.clear(); remote.tick();
        assertTrue(sent.stream().anyMatch(frame -> frame.kind() == InternalWire.VISUAL));
        assertTrue(sent.stream().noneMatch(frame -> frame.kind() == InternalWire.VISUAL_BATCH));
    }
}
