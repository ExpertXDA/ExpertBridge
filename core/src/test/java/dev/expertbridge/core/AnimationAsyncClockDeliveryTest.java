package dev.expertbridge.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnimationAsyncClockDeliveryTest {
    private record Pending(byte[] bytes, LongConsumer completed) {}

    @Test void clockDoesNotStarveBehindContinuousAnimationTraffic() {
        var queue = new ArrayDeque<Pending>();
        var sent = new ArrayList<Wire.AnimationData>();
        ProtectedDispatch transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                queue.addLast(new Pending(bytes, done));
                return true;
            }
            @Override public Retirement captureRetirement(UUID player, long epoch) { return reason -> {}; }
        };
        var delivery = new AnimationDelivery(() -> 0L, (id, data) -> fail("unexpected direct send"), error -> { throw error; });
        delivery.configureDispatch(transport);
        UUID viewer = UUID.randomUUID();
        delivery.negotiate(viewer, 1, dev.expertbridge.api.Animations.SCHEMA);
        for (int tick = 1; tick <= 8; tick++) {
            delivery.beginTick();
            assertTrue(delivery.submit(viewer, new AnimationWire.Heartbeat(), at -> {}, why -> fail(why)));
            assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(tick * 50L, tick * 50L), at -> {}, why -> fail(why)));
            while (!queue.isEmpty()) {
                var item = queue.removeFirst();
                sent.add((Wire.AnimationData) Wire.decode(item.bytes()));
                item.completed().accept(tick * 50L);
            }
        }
        assertEquals(16, sent.size());
        for (int i = 0; i < sent.size(); i++) assertEquals(i + 1, sent.get(i).sequence());
        assertEquals(8, sent.stream().map(packet -> AnimationWire.decode(packet.bytes()))
                .filter(AnimationWire.TickClock.class::isInstance).count());
    }

    @Test void clockAdmissionIsBoundedAndOldEpochCannotAffectReplacement() {
        var queue = new ArrayDeque<Pending>();
        var failures = new AtomicInteger();
        ProtectedDispatch transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                queue.addLast(new Pending(bytes, done));
                return true;
            }
            @Override public Retirement captureRetirement(UUID player, long epoch) { return reason -> {}; }
        };
        var delivery = new AnimationDelivery(() -> 0L, (id, data) -> fail("unexpected direct send"), error -> { throw error; });
        delivery.configureDispatch(transport);
        UUID viewer = UUID.randomUUID();
        delivery.negotiate(viewer, 1, dev.expertbridge.api.Animations.SCHEMA);
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(50, 50), at -> fail("stale commit"), why -> failures.incrementAndGet()));
        assertFalse(delivery.submit(viewer, new AnimationWire.TickClock(100, 100), at -> {}, why -> fail(why)));
        assertEquals(1, queue.size());
        delivery.disconnect(viewer);
        delivery.negotiate(viewer, 2, dev.expertbridge.api.Animations.SCHEMA);
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(150, 150), at -> {}, why -> fail(why)));
        queue.removeFirst().completed().accept(200);
        assertEquals(1, failures.get());
        assertFalse(delivery.submit(viewer, new AnimationWire.TickClock(200, 200), at -> {}, why -> fail(why)));
        var fresh = queue.removeFirst();
        var packet = (Wire.AnimationData) Wire.decode(fresh.bytes());
        assertEquals(2, packet.epoch());
        assertEquals(1, packet.sequence());
        fresh.completed().accept(250);
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(250, 250), at -> {}, why -> fail(why)));
    }

    @Test void rejectedClockDoesNotConsumeSequenceAndUncertainAdmissionRetiresPeer() {
        var calls = new AtomicInteger();
        var retired = new AtomicInteger();
        var stale = new AtomicInteger();
        var queue = new ArrayDeque<Pending>();
        ProtectedDispatch transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                int call = calls.incrementAndGet();
                if (call == 1) return false;
                if (call == 3) { queue.addLast(new Pending(bytes, done));throw new IllegalStateException("uncertain transport"); }
                queue.addLast(new Pending(bytes, done));
                return true;
            }
            @Override public Retirement captureRetirement(UUID player, long epoch) { return reason -> retired.incrementAndGet(); }
        };
        var delivery = new AnimationDelivery(() -> 0L, (id, data) -> fail("unexpected direct send"), error -> { throw error; });
        delivery.configureDispatch(transport);
        UUID viewer = UUID.randomUUID();
        delivery.negotiate(viewer, 1, dev.expertbridge.api.Animations.SCHEMA);
        assertFalse(delivery.submit(viewer, new AnimationWire.TickClock(50, 50), at -> {}, why -> fail(why)));
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(100, 100), at -> {}, why -> fail(why)));
        var admitted = queue.removeFirst();
        assertEquals(1, ((Wire.AnimationData) Wire.decode(admitted.bytes())).sequence());
        admitted.completed().accept(100);
        assertThrows(IllegalStateException.class, () -> delivery.submit(viewer, new AnimationWire.TickClock(150, 150), at -> fail("stale commit"), why -> stale.incrementAndGet()));
        assertEquals(1, retired.get());
        assertFalse(delivery.hasViewer(viewer));
        delivery.negotiate(viewer, 2, dev.expertbridge.api.Animations.SCHEMA);
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(200, 200), at -> {}, why -> fail(why)));
        queue.removeFirst().completed().accept(200);
        assertEquals(1, stale.get());
        assertTrue(delivery.hasViewer(viewer));
    }

    @Test void sceneTransferAndClockRemainOrderedAndComplete() {
        var queue = new ArrayDeque<Pending>();
        var committed = new AtomicInteger();
        ProtectedDispatch transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                queue.addLast(new Pending(bytes, done));return true;
            }
            @Override public Retirement captureRetirement(UUID player, long epoch) { return reason -> {}; }
        };
        var delivery = new AnimationDelivery(() -> 1000L, (id, data) -> fail("unexpected direct send"), error -> { throw error; });
        delivery.configureDispatch(transport);
        UUID viewer = UUID.randomUUID();
        delivery.negotiate(viewer, 1, dev.expertbridge.api.Animations.SCHEMA);
        var actor = new AnimationWire.Actor(UUID.randomUUID(), 1, dev.expertbridge.api.Animations.Kind.PACKET_NPC,
                new dev.expertbridge.api.Animations.Binding("minecraft:overworld", 1, UUID.randomUUID()));
        var pose = new AnimationWire.Pose(actor, UUID.randomUUID(), UUID.randomUUID(), true,
                dev.expertbridge.api.Animations.Layer.additive("test"), 0, 0, Map.of());
        assertTrue(delivery.submitScene(viewer, new AnimationWire.SceneStart(List.of(pose)), at -> committed.incrementAndGet(), why -> fail(why)));
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(1000, 50), at -> committed.incrementAndGet(), why -> fail(why)));
        var first = queue.removeFirst();var firstPacket = (Wire.AnimationData) Wire.decode(first.bytes());
        assertEquals(1, firstPacket.sequence());
        var part = assertInstanceOf(AnimationWire.ScenePart.class, AnimationWire.decode(firstPacket.bytes()));
        assertEquals(List.of(pose), AnimationWire.decodeScene(part.data()).roles());
        first.completed().accept(1000);
        var second = queue.removeFirst();var secondPacket = (Wire.AnimationData) Wire.decode(second.bytes());
        assertEquals(2, secondPacket.sequence());
        assertInstanceOf(AnimationWire.TickClock.class, AnimationWire.decode(secondPacket.bytes()));
        second.completed().accept(1000);
        assertEquals(2, committed.get());
    }

    @Test void clockAndTrafficUseActualOrderedEncryptedOutbox() throws Exception {
        var workers = new ArrayDeque<Runnable>();
        var sent = new ArrayList<Wire.AnimationData>();
        var sender = new VisualSessionCrypto();
        var receiver = new VisualSessionCrypto();
        sender.establish(receiver.publicKey(), 1);
        receiver.establish(sender.publicKey(), 1);
        UUID viewer = UUID.randomUUID();
        var key = new OrderedVisualOutbox.Key(viewer, 1, sender);
        var port = new OrderedVisualOutbox.Port() {
            @Override public boolean current(OrderedVisualOutbox.Key value) { return key.equals(value); }
            @Override public void retire(OrderedVisualOutbox.Key value, String reason) { fail(reason); }
            @Override public void send(OrderedVisualOutbox.Key value, byte[] bytes) {
                try {
                    var encrypted = (Wire.VisualEncrypted) Wire.decode(bytes);
                    sent.add((Wire.AnimationData) Wire.decode(receiver.open(encrypted.bytes())));
                } catch (Exception error) { throw new AssertionError(error); }
            }
        };
        var outbox = new OrderedVisualOutbox(workers::addLast, port, () -> 1000L, 12, 6, 10_000_000, 4, 10_000);
        ProtectedDispatch transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                return offer(bytes, done, failed, false);
            }
            @Override public boolean submitCritical(UUID player, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                return offer(bytes, done, failed, true);
            }
            private boolean offer(byte[] bytes, LongConsumer done, Consumer<String> failed, boolean critical) {
                return outbox.offer(key, bytes, new OrderedVisualOutbox.Completion() {
                    @Override public void dispatched(long at) { done.accept(at); }
                    @Override public void failed(String why) { failed.accept(why); }
                }, critical);
            }
            @Override public Retirement captureRetirement(UUID player, long epoch) { return reason -> outbox.invalidate(key, reason); }
        };
        var delivery = new AnimationDelivery(() -> 1000L, (id, data) -> fail("unexpected direct send"), error -> { throw error; });
        delivery.configureDispatch(transport);
        delivery.negotiate(viewer, 1, dev.expertbridge.api.Animations.SCHEMA);
        assertTrue(delivery.submit(viewer, new AnimationWire.Heartbeat(), at -> {}, why -> fail(why)));
        assertTrue(delivery.submit(viewer, new AnimationWire.TickClock(1000, 50), at -> {}, why -> fail(why)));
        assertFalse(delivery.submit(viewer, new AnimationWire.TickClock(1050, 100), at -> {}, why -> fail(why)));
        outbox.pump(10);
        while (!workers.isEmpty()) {
            Thread worker = new Thread(workers.removeFirst());
            worker.start();worker.join(3000);
            assertFalse(worker.isAlive());
        }
        outbox.pump(10);
        assertEquals(2, sent.size());
        assertEquals(1, sent.get(0).sequence());
        assertInstanceOf(AnimationWire.Heartbeat.class, AnimationWire.decode(sent.get(0).bytes()));
        assertEquals(2, sent.get(1).sequence());
        assertInstanceOf(AnimationWire.TickClock.class, AnimationWire.decode(sent.get(1).bytes()));
        assertEquals(0, outbox.retainedJobs());
        outbox.close();
    }
}
