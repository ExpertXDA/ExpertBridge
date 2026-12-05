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
    private record ToastKey(String owner, String id) {}
    private record PendingToast(long sequence, long expires, Toast toast) {}
    private static final class Peer {
        final long epoch;
        long sequence;
        boolean enabled;
        boolean entries;
        boolean styledEntries;
        final ClientNoticeBudget budget = new ClientNoticeBudget();
        final Map<ToastKey, PendingToast> toasts = new LinkedHashMap<>();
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
    public void negotiateEntries(UUID player, long epoch, boolean enabled) {
        check();
        var peer = peers.get(player);
        if (peer != null && peer.epoch == epoch && supported(player)) peer.entries = enabled;
    }
    @Override public boolean supportsChatEntries(UUID player) { return supported(player) && peers.get(player).entries; }
    public void negotiateStyledEntries(UUID player, long epoch) {
        check();
        if (supportsChatEntries(player) && peers.get(player).epoch == epoch) peers.get(player).styledEntries = true;
    }
    @Override public boolean supportsStyledChatEntries(UUID player) {
        return supportsChatEntries(player) && peers.get(player).styledEntries;
    }
    public void gesture(UUID player, ClientNoticeWire.ToastGesture request) {
        check();
        var peer = peers.get(player);
        if (peer == null || request.epoch() != peer.epoch || !supportsChatEntries(player)) return;
        var key = new ToastKey(request.namespace(), request.id());
        var known = peer.toasts.get(key);
        var owner = owners.get(request.namespace());
        if (known == null || owner == null || owner.closed || known.expires() <= clock.getAsLong()
                || known.sequence() != request.revision()
                || known.toast().actions().stream().noneMatch(action -> action.action().equals(request.action()))) return;
        owner.dismissToast(player, request.id());
        var event = new ToastRequest(player, request.id(), request.action());
        for (var listener : List.copyOf(owner.toastActions)) {
            if (owner.closed) break;
            listener.accept(event);
        }
    }
    public Owner register(String namespace) {
        check(); ClientNoticeWire.namespace(namespace);
        if (owners.size() >= 128 || owners.containsKey(namespace))
            throw new IllegalArgumentException("Notice owner already registered or limit exceeded");
        var owner = new Registration(namespace); owners.put(namespace, owner); return owner;
    }
    private final class Registration implements Owner {
        private final String namespace;
        private boolean closed;
        private final List<Consumer<ToastRequest>> toastActions = new ArrayList<>();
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
            return emit(player, peer, payload);
        }
        @Override public boolean entry(UUID player, ChatEntry entry) {
            check(); Objects.requireNonNull(entry);
            if (closed) throw new IllegalStateException("Notice owner closed");
            if (!supportsChatEntries(player)) return false;
            if (entry.operation() == ChatOperation.STYLED_SYSTEM && !supportsStyledChatEntries(player)) return false;
            var peer = peers.get(player);
            if (peer.sequence == Long.MAX_VALUE) return false;
            return emit(player, peer, ClientNoticeWire.encode(new ClientNoticeWire.Entry(
                    peer.epoch, peer.sequence + 1, namespace, entry)));
        }
        @Override public boolean toast(UUID player, Toast toast) {
            check(); Objects.requireNonNull(toast);
            if (closed) throw new IllegalStateException("Notice owner closed");
            if (toast.actions().stream().anyMatch(action -> !action.action().value().startsWith(namespace + ":")))
                throw new IllegalArgumentException("Foreign toast action");
            if (!supportsChatEntries(player)) return false;
            var peer = peers.get(player);
            long now = clock.getAsLong();
            peer.toasts.values().removeIf(item -> item.expires() <= now);
            var key = new ToastKey(namespace, toast.id());
            if (peer.sequence == Long.MAX_VALUE || peer.toasts.size() >= 8 && !peer.toasts.containsKey(key)) return false;
            long sequence = peer.sequence + 1;
            var packet = new ClientNoticeWire.ToastFrame(peer.epoch, sequence, namespace, toast);
            if (!emit(player, peer, ClientNoticeWire.encode(packet))) return false;
            peer.toasts.put(key, new PendingToast(sequence, now + toast.ttlMillis(), toast));
            return true;
        }
        @Override public boolean dismissToast(UUID player, String id) {
            check();
            if (!dev.expertbridge.api.UiDocument.validOpaqueKey(id)) throw new IllegalArgumentException("Invalid toast ID");
            var peer = peers.get(player);
            if (peer == null || peer.toasts.remove(new ToastKey(namespace, id)) == null) return false;
            if (supportsChatEntries(player) && peer.sequence != Long.MAX_VALUE) {
                var payload = ClientNoticeWire.encode(new ClientNoticeWire.ToastDismiss(peer.epoch, ++peer.sequence, namespace, id));
                send.accept(player, Wire.encode(new Wire.ClientNoticeData(payload)));
            }
            return true;
        }
        @Override public dev.expertbridge.api.Subscription onToastAction(Consumer<ToastRequest> listener) {
            check();
            if (closed) throw new IllegalStateException("Notice owner closed");
            toastActions.add(Objects.requireNonNull(listener));
            return () -> { check(); toastActions.remove(listener); };
        }
        private boolean emit(UUID player, Peer peer, byte[] payload) {
            if (!peer.budget.take(clock.getAsLong(), payload.length)) return false;
            peer.sequence++;
            send.accept(player, Wire.encode(new Wire.ClientNoticeData(payload)));
            return true;
        }
        public void close() {
            check(); if (closed) return;
            var clear = new ChatEntry(ChatOperation.CLEAR_OWNER, "", "", "", "");
            for (var player : List.copyOf(peers.keySet())) {
                entry(player, clear);
                var peer = peers.get(player);
                if (peer == null) continue;
                for (var key : List.copyOf(peer.toasts.keySet()))
                    if (key.owner().equals(namespace)) dismissToast(player, key.id());
            }
            toastActions.clear();
            closed = true;
            owners.remove(namespace, this);
        }
    }
}
