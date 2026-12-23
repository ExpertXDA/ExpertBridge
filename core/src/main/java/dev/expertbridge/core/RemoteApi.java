package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.*;

/** Backend API in explicit proxy mode. Calls/listeners are confined to the platform server thread. */
public final class RemoteApi implements ExpertBridgeApi {
    private ItemStores itemService;

    public void installItemStores(ItemStores service) {
        check();
        if (itemService != null) throw new IllegalStateException("Item storage already installed");
        itemService = Objects.requireNonNull(service);
    }

    @Override
    public boolean hasItemStores() {
        check();
        return itemService != null;
    }

    @Override
    public ItemStores itemStores() {
        check();
        if (itemService == null) throw new UnsupportedOperationException("Item storage adapter unavailable");
        return itemService;
    }

    @Override
    public boolean hasContextInput() {
        return true;
    }

    private final ServerUis uiService;

    @Override
    public boolean hasUis() {
        check();
        return true;
    }

    @Override
    public Uis uis() {
        check();
        return uiService;
    }

    private final ServerVisuals visualService;
    private final ServerWorldVisuals worldService;
    private final Set<UUID> visualPeers = new HashSet<>();

    @Override
    public Visuals visuals() {
        check();
        return visualService;
    }

    @Override public boolean hasWorldVisuals() { check(); return true; }
    @Override public WorldVisuals worldVisuals() { check(); return worldService; }

    private final Map<ActionId, InputContext> contexts = new TreeMap<>();
    private final Set<UUID> contextPeers = new HashSet<>();

    public void registerContext(InputContext c) {
        check();
        if (contexts.size() >= 16
                || !actions.keySet().containsAll(c.actions())
                || contexts.putIfAbsent(c.id(), c) != null)
            throw new IllegalArgumentException("Invalid or duplicate context");
        for (var p : peers.keySet()) sendContexts(p);
    }

    public void unregisterContext(ActionId id) {
        check();
        contexts.remove(id);
        for (var p : peers.keySet()) sendContexts(p);
    }

    public boolean supportsContexts(UUID player) {
        check();
        return state(player) == ClientState.ACTIVE && contextPeers.contains(player);
    }

    @Override
    public boolean supportsWheelInput(UUID player) {
        check();
        var peer = peers.get(player);
        return peer != null && peer.state == ClientState.ACTIVE && peer.version != null
                && BridgeServer.wheelVersion(peer.version);
    }

    private void sendContexts(UUID player) {
        var peer = peers.get(player);
        if (peer == null) return;
        long sequence = ++peer.sent;
        var supported =
                contexts.values().stream()
                        .filter(
                                context ->
                                        available
                                                .getOrDefault(player, Set.of())
                                                .containsAll(context.actions()))
                        .toList();
        sendFrame(
                player,
                peer.token,
                sequence,
                InternalWire.CONTEXTS,
                Wire.encode(new Wire.Contexts(0, supported)));
    }

    private static final class Peer {
        final UUID token;
        long sent, received = -1, epoch, inputSequence;
        final Set<ActionId> holds = new HashSet<>();
        final Set<UUID> nativePackOffers = new LinkedHashSet<>();
        String version;
        List<String> cachedBundles = List.of();
        ClientState state = ClientState.UNKNOWN;
        boolean nativePackBatches;

        Peer(UUID t) {
            token = t;
        }
    }

    private final Thread thread = Thread.currentThread();
    private final String backend;
    private final InternalWire wire;
    private final BiConsumer<UUID, byte[]> sender;
    private final Map<ActionId, ActionDefinition> actions = new TreeMap<>();
    private final Map<UUID, Set<ActionId>> available = new HashMap<>();
    private final Map<UUID, Peer> peers = new HashMap<>();
    private final Map<UUID, UUID> challenges = new HashMap<>();
    private final Map<UUID, Long> lastChallenges = new HashMap<>();
    private final List<Consumer<InputEvent>> inputs = new ArrayList<>();
    private final List<Consumer<SessionEvent>> sessions = new ArrayList<>();
    private final Consumer<RuntimeException> errors;

    public RemoteApi(
            String backend,
            String secret,
            BiConsumer<UUID, byte[]> sender,
            Consumer<RuntimeException> errors) {
        this.backend = backend;
        wire = new InternalWire(secret, backend);
        this.sender = sender;
        this.errors = errors;
        uiService =
                new ServerUis(
                        id -> state(id) == ClientState.ACTIVE,
                        this::sendUi,
                        RemoteApi::now,
                        errors);
        visualService =
                new ServerVisuals(
                        id -> state(id) == ClientState.ACTIVE && visualPeers.contains(id),
                        this::sendVisual,
                        RemoteApi::now);
        visualService.vanillaPackPlan(this::expectVanillaPack);
        visualService.vanillaPackBatchEnd(this::finishNativePackBatch);
        worldService = new ServerWorldVisuals(
                id -> state(id) == ClientState.ACTIVE, this::sendWorld, RemoteApi::now);
    }

    private void sendUi(UUID player, byte[] payload) {
        var peer = peers.get(player);
        if (peer != null) sendFrame(player, peer.token, ++peer.sent, InternalWire.UI, payload);
    }

    private void sendVisual(UUID player, byte[] payload) {
        var peer = peers.get(player);
        if (peer == null) return;
        var packet = Wire.decode(payload);
        if (packet instanceof Wire.VisualData visual)
            sendFrame(player, peer.token, ++peer.sent, InternalWire.VISUAL, visual.payload());
        else if (packet instanceof Wire.VisualBatch)
            // Preserve Put + first Lease in one authenticated internal packet. Expanding the
            // batch here allowed a backend disconnect to leave a proxy instance without a lease.
            sendFrame(player, peer.token, ++peer.sent, InternalWire.VISUAL_BATCH, payload);
    }

    private boolean expectVanillaPack(UUID player, Wire.PackExpectation expectation) {
        var peer = peers.get(player);
        if (peer == null || !peer.nativePackBatches || peer.epoch != expectation.epoch()
                || peer.nativePackOffers.size() >= Wire.NativePackBatch.MAX_PACKS) return false;
        if (peer.nativePackOffers.add(expectation.id()))
            sendFrame(player, peer.token, ++peer.sent, InternalWire.VERSION, Wire.encode(expectation));
        return true;
    }

    private void finishNativePackBatch(UUID player) {
        var peer = peers.get(player);
        if (peer == null || !peer.nativePackBatches || peer.nativePackOffers.isEmpty()) return;
        var packet = new Wire.NativePackBatch(peer.epoch, List.copyOf(peer.nativePackOffers));
        peer.nativePackOffers.clear();
        sendFrame(player, peer.token, ++peer.sent, InternalWire.VERSION, Wire.encode(packet));
    }

    private void sendWorld(UUID player, byte[] payload) {
        var peer = peers.get(player);
        if (peer != null && Wire.decode(payload) instanceof Wire.WorldData world)
            sendFrame(player, peer.token, ++peer.sent, InternalWire.WORLD, world.payload());
    }

    private void sendFrame(UUID player, UUID token, long sequence, int kind, byte[] payload) {
        sender.accept(
                player,
                wire.encode(new InternalWire.Frame(kind, player, token, sequence, payload)));
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private void check() {
        if (Thread.currentThread() != thread)
            throw new IllegalStateException("ExpertBridge backend API requires server thread");
    }

    public void join(UUID p) {
        check();
        quit(p);
        challenges.put(p, UUID.randomUUID());
        challenge(p);
    }

    public void quit(UUID p) {
        check();
        uiService.disconnect(p);
        visualService.disconnect(p);
        worldService.disconnect(p);
        visualPeers.remove(p);
        contextPeers.remove(p);
        var old = peers.remove(p);
        challenges.remove(p);
        lastChallenges.remove(p);
        available.remove(p);
        if (old != null) {
            for (var id : List.copyOf(old.holds)) endLocal(p, old, id);
        }
        if (old != null)
            for (var l : List.copyOf(sessions))
                safe(
                        () ->
                                l.accept(
                                        new SessionEvent(
                                                p,
                                                ClientState.UNKNOWN,
                                                old.epoch,
                                                backend,
                                                false)));
    }

    public void receive(UUID carrier, byte[] bytes) {
        check();
        final InternalWire.Frame f;
        try {
            f = wire.decode(bytes);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (!f.player().equals(carrier)) return;
        if (f.kind() == InternalWire.SYNC) {
            synchronizePeer(carrier, f);
            return;
        }
        var peer = peers.get(carrier);
        if (peer == null || !peer.token.equals(f.token()) || f.sequence() <= peer.received) return;
        peer.received = f.sequence();
        switch (f.kind()) {
            case InternalWire.UI -> receiveUi(carrier, peer, f.payload());
            case InternalWire.INPUT -> receiveInput(carrier, peer, f.payload());
            case InternalWire.VERSION -> receiveVersion(carrier, peer, f.payload());
            case InternalWire.RESOURCE_CACHE -> receiveCache(carrier, peer, f.payload());
            case InternalWire.WORLD -> worldService.receive(carrier, f.payload());
            case InternalWire.STATE -> receiveState(carrier, peer, f.payload());
            default -> {
                // A well-formed frame still consumes its authenticated sequence.
            }
        }
    }

    private void synchronizePeer(UUID carrier, InternalWire.Frame frame) {
        if (frame.sequence() != 0 || frame.payload().length != 16 || peers.containsKey(carrier))
            return;
        var nonce = challenges.get(carrier);
        if (nonce == null) return;
        var payload = ByteBuffer.wrap(frame.payload());
        if (payload.getLong() != nonce.getMostSignificantBits()
                || payload.getLong() != nonce.getLeastSignificantBits()) return;
        peers.put(carrier, new Peer(frame.token()));
        snapshot(carrier);
    }

    private void receiveUi(UUID carrier, Peer peer, byte[] payload) {
        final Wire.Packet packet;
        try {
            packet = Wire.decode(payload);
        } catch (IllegalArgumentException malformed) {
            return;
        }
        if (peer.state != ClientState.ACTIVE || BackendUiRelay.epoch(packet) != peer.epoch) return;
        if (packet instanceof Wire.UiFeatures features) {
            if (features.schema() >= UiDocument.MIN_SCHEMA) {
                int selected = uiService.negotiate(carrier, peer.epoch, features.schema());
                sendFrame(
                        carrier,
                        peer.token,
                        ++peer.sent,
                        InternalWire.UI,
                        Wire.encode(new Wire.UiFeatures(peer.epoch, selected)));
            } else {
                uiService.disable(carrier, Uis.CloseReason.LOCAL_RESET);
            }
        } else if (packet instanceof Wire.UiReady
                || packet instanceof Wire.UiAction
                || packet instanceof Wire.UiClose
                || packet instanceof Wire.UiInventoryOpen
                || packet instanceof Wire.UiInventoryClose) {
            uiService.receive(carrier, packet);
        }
    }

    private void receiveInput(UUID carrier, Peer peer, byte[] payload) {
        if (payload.length < 2) return;
        boolean synthetic = payload[0] == 1;
        final Wire.Packet packet;
        try {
            packet = Wire.decode(Arrays.copyOfRange(payload, 1, payload.length));
        } catch (IllegalArgumentException malformed) {
            return;
        }
        if (!(packet instanceof Wire.Input input)) return;

        // Proxy authenticated the event. The backend enforces its current action availability.
        var definition = actions.get(input.action());
        if (definition == null
                || !definition.events().contains(input.type())
                || (!synthetic
                        && !available.getOrDefault(carrier, Set.of()).contains(input.action())))
            return;
        peer.epoch = input.epoch();
        peer.inputSequence = input.sequence();
        if (input.type() == EventType.HOLD_START && !peer.holds.add(input.action())) return;
        if (input.type() == EventType.HOLD_END && !peer.holds.remove(input.action())) return;
        emitInput(
                new InputEvent(
                        carrier,
                        input.action(),
                        input.type(),
                        input.epoch(),
                        input.sequence(),
                        synthetic));
    }

    private void receiveCache(UUID carrier, Peer peer, byte[] payload) {
        if (peer.state != ClientState.ACTIVE || payload.length < 10) return;
        try {
            var buffer = ByteBuffer.wrap(payload);
            if (buffer.getLong() != peer.epoch) return;
            byte[] data = new byte[buffer.remaining()]; buffer.get(data);
            peer.cachedBundles = MeshCacheWire.decode(data);
            visualService.cachedBundleHashes(carrier, peer.epoch, peer.cachedBundles);
        } catch (IllegalArgumentException invalid) { /* Reject malformed cache inventories. */ }
    }

    private void receiveVersion(UUID carrier, Peer peer, byte[] payload) {
        try {
            var packet = Wire.decode(payload);
            if (packet instanceof Wire.Hello hello) {
                peer.version = hello.version();
                notifySession(carrier, peer);
            } else if (packet instanceof Wire.WorldFeatures features
                    && features.epoch() == peer.epoch && peer.state == ClientState.ACTIVE) {
                worldService.negotiate(carrier, peer.epoch, features.version(), features.nativeFormat());
            } else if (packet instanceof Wire.VisualResync resync && resync.epoch() == peer.epoch
                    && peer.state == ClientState.ACTIVE && visualPeers.contains(carrier)) {
                visualService.snapshot(carrier);
            } else if (packet instanceof Wire.ResourceBusy busy && busy.epoch() == peer.epoch
                    && peer.state == ClientState.ACTIVE) {
                visualService.resourceBusy(carrier, busy.epoch(), busy.namespace(), busy.hash());
            } else if (packet instanceof Wire.ResourceReady ack && ack.epoch() == peer.epoch
                    && peer.state == ClientState.ACTIVE) {
                visualService.resourceReady(carrier, ack);
            } else if (packet instanceof Wire.VisualAssetReady ack) {
                visualService.assetReady(carrier, ack);
            } else if (packet instanceof Wire.AudioBankReady ack) {
                visualService.audioBankReady(carrier, ack);
            } else if (packet instanceof Wire.VisualFeatures features
                    && features.epoch() == peer.epoch
                    && peer.state == ClientState.ACTIVE
                    && visualPeers.contains(carrier)
                    && features.version() >= 1
                    && features.version() <= Visuals.VERSION) {
                visualService.cachedBundleHashes(carrier, peer.epoch, peer.cachedBundles);
                visualService.negotiate(carrier, peer.epoch, features.version());
            }
        } catch (IllegalArgumentException ignored) {
            // Malformed version and feature announcements do not affect the connection.
        }
    }

    private void receiveState(UUID carrier, Peer peer, byte[] payload) {
        if (payload.length < 9 || payload.length > 12) return;
        try {
            var input = new DataInputStream(new ByteArrayInputStream(payload));
            int ordinal = input.readUnsignedByte();
            if (ordinal >= ClientState.values().length) return;
            ClientState previousState = peer.state;
            long previousEpoch = peer.epoch;
            peer.state = ClientState.values()[ordinal];
            peer.epoch = input.readLong();

            if (previousEpoch != peer.epoch || peer.state != ClientState.ACTIVE) {
                peer.cachedBundles = List.of();
                peer.nativePackOffers.clear();
                worldService.disconnect(carrier);
                uiService.disable(
                        carrier,
                        previousEpoch != peer.epoch
                                ? Uis.CloseReason.BACKEND_SWITCH
                                : Uis.CloseReason.CONSENT_REVOKED);
            }
            if (input.available() > 0 && input.readBoolean()) contextPeers.add(carrier);
            else contextPeers.remove(carrier);
            int visualFlags = input.available() > 0 ? input.readUnsignedByte() : 0;
            boolean visual = visualFlags != 0 && peer.state == ClientState.ACTIVE;
            peer.nativePackBatches = visual && (visualFlags & InternalWire.STATE_NATIVE_PACK_BATCHES) != 0;
            if (!peer.nativePackBatches) peer.nativePackOffers.clear();
            int visualVersion = input.available() > 0 ? input.readUnsignedByte() : 1;
            if (visual) {
                visualPeers.add(carrier);
                visualService.cachedBundleHashes(carrier, peer.epoch, peer.cachedBundles);
                visualService.negotiate(carrier, peer.epoch, visualVersion);
                visualService.backendWideResources(carrier, peer.epoch,
                        (visualFlags & InternalWire.STATE_WIDE_RESOURCE_RELAY) != 0);
            } else {
                visualPeers.remove(carrier);
                visualService.disconnect(carrier);
            }
            if (previousState != peer.state || previousEpoch != peer.epoch)
                notifySession(carrier, peer);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void notifySession(UUID carrier, Peer peer) {
        for (var listener : List.copyOf(sessions)) {
            safe(() -> listener.accept(new SessionEvent(carrier, peer.state, peer.epoch, backend)));
        }
    }

    private void emitInput(InputEvent event) {
        for (var listener : List.copyOf(inputs)) safe(() -> listener.accept(event));
    }

    private void endLocal(UUID p, Peer peer, ActionId id) {
        if (peer.holds.remove(id)) {
            var event =
                    new InputEvent(p, id, EventType.HOLD_END, peer.epoch, peer.inputSequence, true);
            emitInput(event);
        }
    }

    public void tick() {
        check();
        uiService.tick();
        visualService.tick();
        worldService.tick();
        long now = now();
        for (var p : List.copyOf(challenges.keySet()))
            if (!peers.containsKey(p) && now - lastChallenges.getOrDefault(p, 0L) >= 1000)
                challenge(p);
    }

    private void challenge(UUID p) {
        UUID token = challenges.get(p);
        if (token == null) return;
        lastChallenges.put(p, now());
        sendFrame(p, token, 0, InternalWire.CHALLENGE, new byte[0]);
    }

    private void safe(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            errors.accept(e);
        }
    }

    private void snapshot(UUID p) {
        var peer = peers.get(p);
        if (peer == null) return;
        var rows =
                available.getOrDefault(p, Set.of()).stream()
                        .map(actions::get)
                        .filter(Objects::nonNull)
                        .toList();
        var batch = new ArrayList<ActionDefinition>();
        boolean first = true;
        for (var definition : rows) {
            int size =
                    batch.stream().mapToInt(row -> encodedManifestSize(row) - 24).sum()
                            + encodedManifestSize(definition);
            if (size > 30_000) {
                sendManifest(p, peer, first, batch);
                first = false;
                batch.clear();
            }
            batch.add(definition);
        }
        sendManifest(p, peer, first, batch);
        if (!contexts.isEmpty()) sendContexts(p);
    }

    private static int encodedManifestSize(ActionDefinition definition) {
        return Wire.encode(new Wire.Manifest(0, 0, false, List.of(definition), List.of())).length;
    }

    private void sendManifest(UUID player, Peer peer, boolean first, List<ActionDefinition> batch) {
        long sequence = ++peer.sent;
        sendFrame(
                player,
                peer.token,
                sequence,
                InternalWire.MANIFEST,
                Wire.encode(new Wire.Manifest(0, sequence, first, batch, List.of())));
    }

    public void register(ActionDefinition a) {
        check();
        if (actions.putIfAbsent(a.id(), a) != null)
            throw new IllegalArgumentException("Already registered: " + a.id());
    }

    public void update(ActionDefinition a) {
        check();
        if (!actions.containsKey(a.id())) throw new IllegalArgumentException("Unknown action");
        for (var e : peers.entrySet()) endLocal(e.getKey(), e.getValue(), a.id());
        actions.put(a.id(), a);
        for (var p : peers.keySet())
            if (available.getOrDefault(p, Set.of()).contains(a.id())) snapshot(p);
    }

    public void unregister(ActionId id) {
        check();
        for (var e : peers.entrySet()) endLocal(e.getKey(), e.getValue(), id);
        actions.remove(id);
        for (var v : available.values()) v.remove(id);
        for (var p : peers.keySet()) snapshot(p);
    }

    public void availability(UUID p, ActionId id, boolean value) {
        check();
        if (!actions.containsKey(id)) throw new IllegalArgumentException("Unknown action");
        var set = available.computeIfAbsent(p, k -> new HashSet<>());
        if (value) {
            if (set.size() >= 128 && !set.contains(id))
                throw new IllegalStateException("Action limit");
            set.add(id);
        } else {
            var peer = peers.get(p);
            if (peer != null) endLocal(p, peer, id);
            set.remove(id);
        }
        snapshot(p);
    }

    public Optional<String> clientVersion(UUID p) {
        check();
        var peer = peers.get(p);
        return peer == null ? Optional.empty() : Optional.ofNullable(peer.version);
    }

    public ClientState state(UUID p) {
        check();
        var peer = peers.get(p);
        return peer == null ? ClientState.UNKNOWN : peer.state;
    }

    public Set<EventType> capabilities(UUID p) {
        return state(p) == ClientState.ACTIVE ? Set.of(EventType.values()) : Set.of();
    }

    public boolean fallbackRequired(UUID p) {
        return state(p) != ClientState.ACTIVE;
    }

    public Subscription onInput(Consumer<InputEvent> l) {
        check();
        inputs.add(l);
        return () -> {
            check();
            inputs.remove(l);
        };
    }

    public Subscription onSession(Consumer<SessionEvent> l) {
        check();
        sessions.add(l);
        return () -> {
            check();
            sessions.remove(l);
        };
    }
}
