package dev.expertbridge.core;

import dev.expertbridge.api.ClientNotices;
import java.util.*;
import java.util.function.*;

/** Consent/capability gated, namespace-owned one-shot notices. No queue survives a session. */
public final class ServerClientNotices implements ClientNotices {
    private final Thread thread = Thread.currentThread();
    private final Predicate<UUID> active;
    private final BiConsumer<UUID, byte[]> send;
    private final LongSupplier clock;
    private final Map<String, Registration> owners = new HashMap<>();
    private final Map<UUID, Peer> peers = new HashMap<>();
    private static final class Peer {
        final long epoch;
        long sequence;
        boolean enabled;
        final ClientNoticeBudget budget = new ClientNoticeBudget();
        Peer(long epoch) { this.epoch = epoch; }
    }
    public ServerClientNotices(Predicate<UUID> active, BiConsumer<UUID, byte[]> send, LongSupplier clock) {
        this.active = Objects.requireNonNull(active);
        this.send = Objects.requireNonNull(send);
        this.clock = Objects.requireNonNull(clock);
    }
    private void check() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Notices owning thread");
    }
    public void negotiate(UUID player, long epoch, int version) {
        check();
        if (!active.test(player)) { disconnect(player); return; }
        var peer = peers.get(player);
        // Repeat announcements cannot reset sequence or rate budgets within this session.
        if (peer == null || peer.epoch != epoch) { peer = new Peer(epoch); peers.put(player, peer); }
        peer.enabled = version == VERSION;
    }
    public void disconnect(UUID player) { check(); peers.remove(player); }
    public boolean supported(UUID player) { check(); return active.test(player) && peers.containsKey(player) && peers.get(player).enabled; }
    public Owner register(String namespace) {
        check(); ClientNoticeWire.namespace(namespace);
        if (owners.size() >= 128 || owners.containsKey(namespace))
            throw new IllegalArgumentException("Notice owner already registered or limit exceeded");
        var owner = new Registration(namespace); owners.put(namespace, owner); return owner;
    }
    private final class Registration implements Owner {
        private final String namespace;
        private boolean closed;
        Registration(String namespace) { this.namespace = namespace; }
        public boolean chat(UUID player, Notice notice) {
            check(); Objects.requireNonNull(player); Objects.requireNonNull(notice);
            if (closed) throw new IllegalStateException("Notice owner closed");
            // Validate ownership even when the recipient has no negotiated capability.
            new ClientNoticeWire.Show(0, 1, namespace, notice);
            if (!supported(player)) return false;
            var peer = peers.get(player);
            if (peer.sequence == Long.MAX_VALUE) return false;
            byte[] payload = ClientNoticeWire.encode(new ClientNoticeWire.Show(
                    peer.epoch, peer.sequence + 1, namespace, notice));
            if (!peer.budget.take(clock.getAsLong(), payload.length)) return false;
            peer.sequence++;
            send.accept(player, Wire.encode(new Wire.ClientNoticeData(payload)));
            return true;
        }
        public void close() {
            check(); if (closed) return; closed = true; owners.remove(namespace, this);
        }
    }
}
