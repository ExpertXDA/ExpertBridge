package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientNoticesTest {
    private final UUID viewer = UUID.randomUUID();
    private final ActionId open = new ActionId("example:open");
    private ClientNotices.Notice notice() {
        return new ClientNotices.Notice("Друг invites you · {open} to open", Map.of("open", open));
    }
    private ClientNoticeWire.Show show(long epoch, long sequence) {
        return new ClientNoticeWire.Show(epoch, sequence, "example", notice());
    }
    @Test void codecIsBoundedImmutableDeterministicAndRejectsMalformedFrames() throws Exception {
        var show = show(9, 1);
        assertEquals(show, ClientNoticeWire.decode(ClientNoticeWire.encode(show)));
        var feature = new ClientNoticeWire.Features(9, ClientNotices.VERSION);
        assertEquals(feature, ClientNoticeWire.decode(ClientNoticeWire.encode(feature)));
        var data = new Wire.ClientNoticeData(ClientNoticeWire.encode(show));
        byte[] mutated = data.payload(); mutated[0] = 99;
        assertEquals(show, ClientNoticeWire.decode(data.payload()));
        assertEquals(show, ClientNoticeWire.decode(((Wire.ClientNoticeData) Wire.decode(Wire.encode(data))).payload()));
        assertEquals(43, Byte.toUnsignedInt(Wire.encode(data)[0]));
        assertThrows(UnsupportedOperationException.class, () -> notice().keyBindings().clear());
        var input = new HashMap<>(notice().keyBindings());
        var snapshot = new ClientNotices.Notice("{open}", input); input.clear();
        assertEquals(Map.of("open", open), snapshot.keyBindings());
        byte[] bytes = ClientNoticeWire.encode(show);
        for (int i = 0; i < bytes.length; i++) {
            byte[] prefix = Arrays.copyOf(bytes, i);
            assertThrows(IllegalArgumentException.class, () -> ClientNoticeWire.decode(prefix));
        }
        assertThrows(IllegalArgumentException.class, () -> ClientNoticeWire.decode(Arrays.copyOf(bytes, bytes.length + 1)));
        assertThrows(IllegalArgumentException.class, () -> ClientNoticeWire.decode(new byte[8193]));
        assertThrows(IllegalArgumentException.class, () -> new Wire.ClientNoticeData(new byte[8193]));
        assertThrows(IllegalArgumentException.class, () -> new ClientNotices.Notice("x".repeat(2049)));
        assertThrows(IllegalArgumentException.class, () -> new ClientNotices.Notice(""));
        assertThrows(IllegalArgumentException.class, () -> new ClientNotices.Notice("x", Map.of("{open}", open)));
        var excessive = new HashMap<String, ActionId>();
        for (int i = 0; i < 9; i++) excessive.put("key" + i, open);
        assertThrows(IllegalArgumentException.class, () -> new ClientNotices.Notice("x", excessive));
        assertThrows(IllegalArgumentException.class, () -> new ClientNoticeWire.Show(1, 0, "example", notice()));
        assertThrows(IllegalArgumentException.class, () -> new ClientNoticeWire.Show(1, 1, "other", notice()));
        assertThrows(IllegalArgumentException.class, () -> new ClientNoticeWire.Show(1, 1, "bad:name", notice()));
        var maximum = new LinkedHashMap<String, ActionId>();
        for (int i = 0; i < 8; i++) maximum.put("k" + i + "x".repeat(30), new ActionId("example:" + "a".repeat(120)));
        var largest = new ClientNoticeWire.Show(1, 1, "example", new ClientNotices.Notice("語".repeat(2048), maximum));
        assertEquals(largest, ClientNoticeWire.decode(ClientNoticeWire.encode(largest)));
        var raw = new ByteArrayOutputStream(); var out = new DataOutputStream(raw);
        out.writeByte(1); out.writeLong(1); out.writeLong(1); out.writeUTF("example"); out.writeUTF("{open}"); out.writeByte(2);
        for (int i = 0; i < 2; i++) { out.writeUTF("open"); out.writeUTF(open.value()); }
        assertThrows(IllegalArgumentException.class, () -> ClientNoticeWire.decode(raw.toByteArray()));
    }
    @Test void serverRequiresCurrentConsentFeatureOwnershipAndCleansUp() throws Exception {
        var active = new AtomicBoolean(false); var now = new AtomicLong(); var sent = new ArrayList<ClientNoticeWire.Show>();
        var service = new ServerClientNotices(p -> active.get(), (p,b) -> sent.add((ClientNoticeWire.Show)
                ClientNoticeWire.decode(((Wire.ClientNoticeData) Wire.decode(b)).payload())), now::get);
        var owner = service.register("example");
        assertThrows(IllegalArgumentException.class, () -> service.register("example"));
        assertFalse(owner.chat(viewer, notice()));
        service.negotiate(viewer, 1, 1); active.set(true);
        assertFalse(service.supported(viewer));
        service.negotiate(viewer, 1, 2); assertFalse(service.supported(viewer));
        service.negotiate(viewer, 1, 1); assertTrue(service.supported(viewer));
        assertTrue(owner.chat(viewer, notice()));
        assertEquals(show(1, 1), sent.getLast());
        var foreign = new ClientNotices.Notice("{open}", Map.of("open", new ActionId("foreign:open")));
        assertThrows(IllegalArgumentException.class, () -> owner.chat(viewer, foreign));
        owner.close(); owner.close();
        assertThrows(IllegalStateException.class, () -> owner.chat(viewer, notice()));
        var replacement = service.register("example"); assertTrue(replacement.chat(viewer, notice()));
        assertEquals(2, sent.getLast().sequence());
        active.set(false); assertFalse(replacement.chat(viewer, notice()));
        active.set(true); service.disconnect(viewer); assertFalse(service.supported(viewer));
        service.negotiate(viewer, 2, 1); assertTrue(replacement.chat(viewer, notice()));
        assertEquals(show(2, 1), sent.getLast());
        var failure = new AtomicReference<Throwable>();
        Thread thread = new Thread(() -> { try { service.supported(viewer); } catch (Throwable e) { failure.set(e); } });
        thread.start(); thread.join(); assertInstanceOf(IllegalStateException.class, failure.get());
    }
    @Test void styledChatRequiresAnExplicitCapabilityForTheCurrentEpoch() {
        var sent = new ArrayList<byte[]>();
        var service = new ServerClientNotices(player -> true, (player, bytes) -> sent.add(bytes), () -> 0);
        try (var owner = service.register("example")) {
            var styled = new ClientNotices.ChatEntry(ClientNotices.ChatOperation.STYLED_SYSTEM, "example", "", "§ahello", "");
            var feature = new ClientNoticeWire.StyledEntries(10);
            assertEquals(feature, ClientNoticeWire.decode(ClientNoticeWire.encode(feature)));
            service.negotiate(viewer, 10, ClientNotices.VERSION);
            service.negotiateEntries(viewer, 10, true);
            service.negotiateStyledEntries(viewer, 9);
            assertFalse(owner.entry(viewer, styled));
            service.negotiateStyledEntries(viewer, 10);
            assertTrue(owner.entry(viewer, styled));
            assertEquals(1, sent.size());
            var wire = (Wire.ClientNoticeData) Wire.decode(sent.getFirst());
            assertEquals(styled, ((ClientNoticeWire.Entry) ClientNoticeWire.decode(wire.payload())).entry());
            service.negotiate(viewer, 11, ClientNotices.VERSION);
            service.negotiateEntries(viewer, 11, true);
            assertFalse(owner.entry(viewer, styled));
        }
    }

    @Test void rateLimitsAreSlidingGlobalAcrossOwnersAndDoNotResetOnRepeatedFeatures() {
        var now = new AtomicLong(999); var service = new ServerClientNotices(p -> true, (p,b) -> {}, now::get);
        var a = service.register("example"); var b = service.register("other");
        service.negotiate(viewer, 8, 1);
        for (int i = 0; i < 4; i++) assertTrue(a.chat(viewer, notice()));
        now.set(1000); service.negotiate(viewer, 8, 0);
        assertFalse(service.supported(viewer)); service.negotiate(viewer, 8, 1);
        assertFalse(b.chat(viewer, new ClientNotices.Notice("not a new budget")));
        now.set(1998); assertFalse(a.chat(viewer, notice()));
        now.set(1999); assertTrue(a.chat(viewer, notice()));
        service.negotiate(viewer, 9, 1);
        var large = new ClientNotices.Notice("語".repeat(2048));
        assertTrue(a.chat(viewer, large)); assertTrue(a.chat(viewer, large)); assertFalse(a.chat(viewer, large));
        assertFalse(a.chat(UUID.randomUUID(), notice()));
    }
    @Test void clientRequiresAnnouncementActiveEpochAndRejectsReplayEvenAfterRateDrop() {
        var replica = new ClientNoticeReplica();
        assertFalse(replica.accept(show(4,1), true, 4, 0));
        replica.announce(4);
        assertFalse(replica.accept(show(4,1), false, 4, 0));
        assertFalse(replica.accept(show(3,1), true, 4, 0));
        assertFalse(replica.accept(show(4,1), true, 3, 0));
        for (int i = 1; i <= 4; i++) assertTrue(replica.accept(show(4,i), true, 4, 0));
        assertFalse(replica.accept(show(4,5), true, 4, 0));
        replica.announce(4);
        assertFalse(replica.accept(show(4,6), true, 4, 999));
        assertFalse(replica.accept(show(4,5), true, 4, 1000));
        assertFalse(replica.accept(show(4,6), true, 4, 1000));
        assertTrue(replica.accept(show(4,7), true, 4, 1000));
        replica.announce(5); assertTrue(replica.accept(show(5,1), true, 5, 1000));
        assertFalse(replica.accept(show(4,8), true, 5, 2000));
        replica.reset(); assertFalse(replica.accept(show(5,2), true, 5, 2000));
    }
    @Test void bridgeDirectionAndConsentCannotBeBypassedByFeaturesOrClientNotices() {
        var sent = new ArrayList<Wire.Packet>();
        var bridge = new BridgeServer("network", "backend", "1.0.0", 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID p, byte[] bytes) { sent.add(Wire.decode(bytes)); }
                    public void warn(UUID p, ClientState state) {}
                }, () -> 0L, e -> { throw e; });
        bridge.connect(viewer);
        bridge.receive(viewer, Wire.encode(new Wire.Hello(1,"1.3.0")));
        long epoch = ((Wire.Welcome) sent.getFirst()).epoch();
        var owner = bridge.clientNotices().register("example");
        var features = new Wire.ClientNoticeData(ClientNoticeWire.encode(new ClientNoticeWire.Features(epoch, 1)));
        bridge.receive(viewer, Wire.encode(features)); assertFalse(bridge.clientNotices().supported(viewer));
        bridge.receive(viewer, Wire.encode(new Wire.Consent(epoch, true)));
        long revision = sent.stream().filter(p -> p instanceof Wire.Manifest).mapToLong(p -> ((Wire.Manifest) p).revision()).max().orElseThrow();
        bridge.receive(viewer, Wire.encode(new Wire.Ack(epoch, revision)));
        assertEquals(ClientState.ACTIVE, bridge.state(viewer));
        bridge.receive(viewer, Wire.encode(new Wire.ClientNoticeData(ClientNoticeWire.encode(new ClientNoticeWire.Features(epoch - 1, 1)))));
        assertFalse(bridge.clientNotices().supported(viewer));
        bridge.receive(viewer, Wire.encode(features)); assertTrue(owner.chat(viewer, notice()));
        int count = sent.size();
        bridge.receive(viewer, Wire.encode(new Wire.ClientNoticeData(ClientNoticeWire.encode(show(epoch, 2)))));
        assertEquals(count, sent.size());
        bridge.receive(viewer, Wire.encode(new Wire.Consent(epoch, false)));
        assertFalse(bridge.clientNotices().supported(viewer)); assertFalse(owner.chat(viewer, notice()));
        bridge.switchBackend(viewer, "next"); assertFalse(bridge.clientNotices().supported(viewer));
        bridge.disconnect(viewer); assertFalse(owner.chat(viewer, notice()));
    }
}
