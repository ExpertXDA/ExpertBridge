package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.function.*;

/** Serialized proxy routing. Caller must first authenticate the current backend/token/sequence. */
public final class BackendUiRelay {
    private final Thread thread = Thread.currentThread();
    private final LongSupplier clock;
    private final BiConsumer<UUID, byte[]> client, backend;
    private final Map<UUID, Peer> peers = new HashMap<>();

    private static final class Peer {
        final String backend;
        final long epoch;
        boolean active;
        int schema = -1, maximumOffered, confirmedSchema = -1, requests, bytes;
        long period;
        final Set<UUID> views = new HashSet<>();
        final UiSessionGuard guard = new UiSessionGuard();

        Peer(String backend, long epoch, long now) {
            this.backend = backend;
            this.epoch = epoch;
            period = now;
        }
    }

    public BackendUiRelay(
            LongSupplier clock, BiConsumer<UUID, byte[]> client, BiConsumer<UUID, byte[]> backend) {
        this.clock = clock;
        this.client = client;
        this.backend = backend;
    }

    private void check() {
        if (Thread.currentThread() != thread)
            throw new IllegalStateException("UI relay requires proxy executor");
    }

    public void session(UUID player, String source, long epoch, boolean active) {
        check();
        var peer = peers.get(player);
        if (peer == null || peer.epoch != epoch || !peer.backend.equals(source)) {
            clear(player);
            peer = new Peer(source, epoch, clock.getAsLong());
            peers.put(player, peer);
        }
        if (!active) {
            closeViews(player, peer);
            peer.schema = -1;
            peer.maximumOffered = 0;
            peer.confirmedSchema = -1;
        }
        peer.active = active;
    }

    private void closeViews(UUID player, Peer peer) {
        for (var id : List.copyOf(peer.views))
            client.accept(player, Wire.encode(new Wire.UiClose(peer.epoch, id)));
        peer.guard.reset();
        peer.views.clear();
    }

    public void clear(UUID player) {
        check();
        var old = peers.remove(player);
        if (old != null) closeViews(player, old);
    }

    public Optional<Wire.UiFeatures> features(UUID player) {
        check();
        var peer = peers.get(player);
        return peer == null || !peer.active || peer.schema < 0
                ? Optional.empty()
                : Optional.of(new Wire.UiFeatures(peer.epoch, peer.schema));
    }

    private void budget(Peer peer) {
        long now = clock.getAsLong();
        if (now - peer.period >= 1000) {
            peer.period = now;
            peer.requests = peer.bytes = 0;
        }
    }

    public static long epoch(Wire.Packet packet) {
        return switch (packet) {
            case Wire.UiFeatures p -> p.epoch();
            case Wire.UiChunk p -> p.epoch();
            case Wire.UiClose p -> p.epoch();
            case Wire.UiReady p -> p.epoch();
            case Wire.UiAction p -> p.epoch();
            case Wire.UiResult p -> p.epoch();
            case Wire.UiInventoryOpen p -> p.epoch();
            case Wire.UiInventoryClose p -> p.epoch();
            default -> -1;
        };
    }

    private static UUID view(Wire.Packet packet) {
        return switch (packet) {
            case Wire.UiChunk p -> p.session();
            case Wire.UiClose p -> p.session();
            case Wire.UiReady p -> p.session();
            case Wire.UiAction p -> p.session();
            case Wire.UiResult p -> p.session();
            default -> null;
        };
    }

    /** True means a UI packet was consumed, including rejected packets. It must not reach another UI owner. */
    public boolean fromClient(UUID player, Wire.Packet packet) {
        check();
        long epoch = epoch(packet);
        if (epoch < 0) return false;
        var peer = peers.get(player);
        if (peer == null || !peer.active || peer.epoch != epoch) return true;
        budget(peer);
        boolean cleanup =
                packet instanceof Wire.UiClose
                        || packet instanceof Wire.UiInventoryClose
                        || packet instanceof Wire.UiFeatures features && features.schema() == 0;
        if (!cleanup && ++peer.requests > 256) return true;
        if (packet instanceof Wire.UiFeatures features) {
            if (features.schema() < UiDocument.MIN_SCHEMA) {
                peer.schema = 0;
                peer.confirmedSchema = -1;
                peer.maximumOffered = 0;
                closeViews(player, peer);
            } else {
                peer.maximumOffered =
                        Math.max(
                                peer.maximumOffered,
                                Math.min(UiDocument.SCHEMA, features.schema()));
                peer.schema =
                        peer.confirmedSchema >= UiDocument.MIN_SCHEMA
                                ? peer.confirmedSchema
                                : Math.min(UiDocument.SCHEMA, features.schema());
            }
            backend.accept(player, Wire.encode(new Wire.UiFeatures(epoch, peer.schema)));
            return true;
        }
        if (peer.schema < UiDocument.MIN_SCHEMA) return true;
        if (!(packet instanceof Wire.UiAction
                || packet instanceof Wire.UiReady
                || packet instanceof Wire.UiClose
                || packet instanceof Wire.UiInventoryOpen
                || packet instanceof Wire.UiInventoryClose)) return true;
        UUID id = view(packet);
        if (id != null && !peer.views.contains(id)) return true;
        backend.accept(player, Wire.encode(packet));
        if (packet instanceof Wire.UiClose) {
            peer.views.remove(id);
            peer.guard.close(id);
        }
        return true;
    }

    public boolean fromBackend(UUID player, String source, Wire.Packet packet) {
        check();
        var peer = peers.get(player);
        if (peer == null
                || !peer.active
                || peer.schema < UiDocument.MIN_SCHEMA
                || !peer.backend.equals(source)
                || epoch(packet) != peer.epoch) return false;
        if (packet instanceof Wire.UiFeatures features) {
            if (features.schema() < UiDocument.MIN_SCHEMA
                    || features.schema() > peer.maximumOffered
                    || features.schema() < peer.confirmedSchema) return false;
            peer.confirmedSchema = peer.schema = features.schema();
            client.accept(player, Wire.encode(packet));
            return true;
        }
        if (!(packet instanceof Wire.UiChunk
                || packet instanceof Wire.UiClose
                || packet instanceof Wire.UiResult)) return false;
        UUID id = view(packet);
        budget(peer);
        byte[] bytes = Wire.encode(packet);
        if (packet instanceof Wire.UiChunk chunk) {
            if (!peer.views.contains(id)) {
                if (chunk.index() != 0 || peer.views.size() >= 129 || !peer.guard.observe(id))
                    return false;
                peer.views.add(id);
            }
            if (peer.bytes + bytes.length > 512 * 1024) {
                peer.views.remove(id);
                peer.guard.close(id);
                byte[] close = Wire.encode(new Wire.UiClose(peer.epoch, id));
                client.accept(player, close);
                backend.accept(player, close);
                return false;
            }
            peer.bytes += bytes.length;
        } else if (!peer.views.contains(id)) return false;
        client.accept(player, bytes);
        if (packet instanceof Wire.UiClose) {
            peer.views.remove(id);
            peer.guard.close(id);
        }
        return true;
    }
}
