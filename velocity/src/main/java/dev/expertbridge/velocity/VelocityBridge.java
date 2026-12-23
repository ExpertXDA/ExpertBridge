package dev.expertbridge.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;

import dev.expertbridge.api.BridgeServices;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.InputEvent;
import dev.expertbridge.core.BackendUiRelay;
import dev.expertbridge.core.BackendVisualRelay;
import dev.expertbridge.core.BackendWorldRelay;
import dev.expertbridge.core.ServerWorldVisuals;
import dev.expertbridge.core.WorldWire;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.MeshCacheWire;
import dev.expertbridge.core.VisualWire;
import dev.expertbridge.core.Wire;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Proxy owns protocol epochs and serializes all backend relay work on one executor. */
public final class VelocityBridge {
    private static final long INGRESS_METRICS_LOG_INTERVAL_MILLIS = 60_000;
    private static final MinecraftChannelIdentifier MAIN =
            MinecraftChannelIdentifier.from(Wire.CHANNEL);
    private static final MinecraftChannelIdentifier INTERNAL =
            MinecraftChannelIdentifier.from(InternalWire.CHANNEL);

    private final ProxyServer proxy;
    private final Logger log;
    private final Path directory;
    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(
                    task -> new Thread(task, "ExpertBridge proxy"));
    private final CompletableFuture<ExpertBridgeApi> ready = new CompletableFuture<>();
    private final Map<UUID, BackendPeer> peers = new HashMap<>();
    private final Map<UUID, List<String>> resourceInventories = new HashMap<>();
    private BridgeServer bridge;
    private BackendVisualRelay visualRelay;
    private BackendWorldRelay worldRelay;
    private BackendUiRelay uiRelay;
    private BackendActions actions;
    private ClientIngressAdmission clientIngress;
    private final BackendIngressAdmission backendIngress = new BackendIngressAdmission();
    private Properties config;
    private String secret;
    private long nextIngressMetricsLogMillis;
    private long loggedPreAuthRejectedFrames;
    private long loggedPreAuthRejectedBytes;

    @Inject
    public VelocityBridge(ProxyServer proxy, Logger log, @DataDirectory Path directory) {
        this.proxy = proxy;
        this.log = log;
        this.directory = directory;
    }

    /** Other proxy plugins submit API work here because Velocity has no global main thread. */
    public CompletableFuture<Void> execute(Consumer<ExpertBridgeApi> task) {
        return ready.thenAcceptAsync(task, executor);
    }

    @Subscribe
    public void initialize(ProxyInitializeEvent event) {
        var settings = VelocitySettings.load(directory);
        config = settings.values();
        secret = settings.secret();
        CompletableFuture.runAsync(this::initializeBridge, executor).join();
        proxy.getChannelRegistrar().register(MAIN, INTERNAL);
        registerCommand();
        executor.scheduleAtFixedRate(this::tick, 50, 50, TimeUnit.MILLISECONDS);
    }

    private void initializeBridge() {
        int inputRate =
                Integer.parseInt(config.getProperty("limits.max-input-events-per-second"));
        clientIngress = new ClientIngressAdmission(inputRate);
        bridge =
                new BridgeServer(
                        config.getProperty("identity.network-id"),
                        "proxy",
                        config.getProperty("client.minimum-version"),
                        Integer.parseInt(config.getProperty("limits.max-actions-per-player")),
                        inputRate,
                        Long.parseLong(config.getProperty("protocol.handshake-timeout-ms")),
                        new BridgeServer.Transport() {
                            @Override
                            public void send(UUID player, byte[] bytes) {
                                sendClient(player, bytes);
                            }

                            @Override
                            public void warn(UUID player, ClientState state) {
                                proxy.getPlayer(player)
                                        .ifPresent(client -> download(client, state));
                            }
                        },
                        VelocityBridge::now,
                        error -> log.error("ExpertBridge API listener failed", error));
        bridge.onVisualCache((player, hashes) -> {
            resourceInventories.put(player, List.copyOf(hashes));
            var peer = peers.get(player);
            if (peer != null && peer.synced && bridge.clients().state(player) == ClientState.ACTIVE)
                sendInventory(player, peer, hashes);
        });
        bridge.onResourceReady((player, ready) -> {
            var peer = peers.get(player);
            if (peer != null && peer.synced && peer.epoch == ready.epoch())
                sendBackend(player, peer, InternalWire.VERSION, Wire.encode(ready));
        });
        bridge.backendUiRelay();
        uiRelay =
                new BackendUiRelay(
                        VelocityBridge::now,
                        this::sendClient,
                        (player, data) -> {
                            var peer = peers.get(player);
                            if (peer != null) sendBackend(player, peer, InternalWire.UI, data);
                        });
        bridge.warningOnce(
                Boolean.parseBoolean(
                        config.getProperty("client.warning-once-per-network-session")));
        bridge.manifestBudget(Integer.parseInt(config.getProperty("limits.max-manifest-bytes")));
        bridge.input().onInput(this::input);
        bridge.clients().onSession(this::session);
        actions = new BackendActions(log, bridge.backendInput(), peers);
        BridgeServices.install(bridge);
        visualRelay = new BackendVisualRelay(bridge.visuals());
        visualRelay.onResourceTimeout((player, resource) -> {
            var peer = peers.get(player);
            if (peer != null && peer.synced)
                sendBackend(player, peer, InternalWire.VERSION,
                        Wire.encode(new Wire.ResourceReady(peer.epoch, resource.namespace(), resource.sha256(), false)));
        });
        worldRelay = new BackendWorldRelay((ServerWorldVisuals) bridge.worldVisuals(),
                VelocityBridge::now, (player, data) -> {
                    var peer = peers.get(player);
                    if (peer != null) sendBackend(player, peer, InternalWire.WORLD, data);
                });
        ready.complete(bridge);
    }

    private void sendClient(UUID id, byte[] data) {
        if (data.length > 0 && (data[0] & 0xff) == 14) {
            bridge.sendProtectedVisual(id, data);
            return;
        }
        proxy.getPlayer(id).ifPresent(player -> player.sendPluginMessage(MAIN, data));
    }

    private void registerCommand() {
        proxy.getCommandManager()
                .register(
                        proxy.getCommandManager().metaBuilder("expertbridge").plugin(this).build(),
                        new SimpleCommand() {
                            @Override
                            public void execute(Invocation invocation) {
                                if (invocation.source() instanceof Player player) {
                                    executor.execute(
                                            () -> {
                                                var state =
                                                        bridge.clients()
                                                                .state(player.getUniqueId());
                                                if (invocation.arguments().length == 1
                                                        && invocation.arguments()[0]
                                                                .equalsIgnoreCase("download"))
                                                    download(player, state);
                                                else
                                                    player.sendMessage(
                                                            Component.text(
                                                                    "ExpertBridge: " + state));
                                            });
                                }
                            }

                            @Override
                            public List<String> suggest(Invocation invocation) {
                                return List.of("status", "download");
                            }
                        });
    }

    private void tick() {
        try {
            logBackendIngressMetrics(now());
            bridge.tick();
            visualRelay.tick();
            worldRelay.tick();
            for (var entry : peers.entrySet()) {
                entry.getValue()
                        .incoming
                        .expire(
                                now(),
                                ordered ->
                                        dispatchBackend(
                                                entry.getKey(), entry.getValue(), ordered));
                recoverGap(entry.getKey(), entry.getValue());
            }
            for (var entry : peers.entrySet())
                for (var resourceState : visualRelay.readiness(entry.getKey()))
                    sendBackend(entry.getKey(), entry.getValue(), InternalWire.VERSION,
                            Wire.encode(new Wire.VisualAssetReady(entry.getValue().epoch,
                                    resourceState.preparation().asset(), resourceState.preparation().hash(),
                                    resourceState.preparation().request(), resourceState.ready())));
        } catch (RuntimeException error) {
            log.error("ExpertBridge tick failed", error);
        }
    }

    private void logBackendIngressMetrics(long nowMillis) {
        if (nowMillis < nextIngressMetricsLogMillis) return;
        nextIngressMetricsLogMillis = nowMillis + INGRESS_METRICS_LOG_INTERVAL_MILLIS;
        var metrics = backendIngress.preAuthMetrics();
        if (metrics.rejectedFrames() == loggedPreAuthRejectedFrames
                && metrics.rejectedBytes() == loggedPreAuthRejectedBytes) return;
        log.warn(
                "Backend pre-auth admission rejected {} frames and {} bytes since startup",
                metrics.rejectedFrames(),
                metrics.rejectedBytes());
        loggedPreAuthRejectedFrames = metrics.rejectedFrames();
        loggedPreAuthRejectedBytes = metrics.rejectedBytes();
    }

    @Subscribe
    public void backend(ServerPostConnectEvent event) {
        var player = event.getPlayer();
        var connection = player.getCurrentServer().orElseThrow();
        String backend = connection.getServerInfo().getName();
        UUID playerId = player.getUniqueId();
        long transition = backendIngress.beginSwitch(playerId);
        try {
            executor.execute(
                    () -> {
                        try {
                            switchBackend(playerId, backend);
                            backendIngress.completeSwitch(playerId, transition, backend, connection);
                        } catch (RuntimeException | Error failure) {
                            backendIngress.cancelSwitch(playerId, transition);
                            throw failure;
                        }
                    });
        } catch (RejectedExecutionException rejected) {
            backendIngress.cancelSwitch(playerId, transition);
        }
    }

    private void switchBackend(UUID player, String backend) {
        resourceInventories.remove(player);
        uiRelay.clear(player);
        visualRelay.clear(player);
        worldRelay.clear(player);
        var previous = peers.get(player);
        if (previous == null) bridge.connect(player, backend);
        else bridge.switchBackend(player, backend);
        actions.clearContexts(player);
        var next = new BackendPeer(backend);
        actions.replacePeer(player, next);
    }

    @Subscribe
    public void disconnect(DisconnectEvent event) {
        UUID player = event.getPlayer().getUniqueId();
        clientIngress.beginDisconnect(player);
        long backendTransition = backendIngress.beginDisconnect(player);
        try {
            executor.execute(
                    () -> {
                        try {
                            disconnect(player);
                        } finally {
                            clientIngress.finishDisconnect(player);
                            backendIngress.finishDisconnect(player, backendTransition);
                        }
                    });
        } catch (RejectedExecutionException rejected) {
            clientIngress.finishDisconnect(player);
            backendIngress.finishDisconnect(player, backendTransition);
        }
    }

    private void disconnect(UUID player) {
        RuntimeException failure = null;
        for (Runnable action : List.<Runnable>of(
                () -> uiRelay.clear(player), () -> visualRelay.disconnect(player),
                () -> worldRelay.disconnect(player), () -> bridge.disconnect(player),
                () -> actions.clearContexts(player), () -> actions.removePeer(player),
                () -> resourceInventories.remove(player))) {
            try { action.run(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error && failure.getSuppressed().length < 16) failure.addSuppressed(error);
            }
        }
        if (failure != null) throw failure;
    }

    @Subscribe
    public void message(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(MAIN) && !event.getIdentifier().equals(INTERNAL)) return;
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        byte[] data = event.getData();
        if (data.length > Wire.MAX_BYTES) return;
        if (event.getIdentifier().equals(MAIN) && event.getSource() instanceof Player player) {
            enqueueClient(player.getUniqueId(), data);
        } else if (event.getIdentifier().equals(INTERNAL)
                && event.getSource() instanceof ServerConnection connection) {
            UUID player = connection.getPlayer().getUniqueId();
            String backend = connection.getServerInfo().getName();
            enqueueBackend(player, backend, connection, data);
        }
    }

    private void enqueueBackend(
            UUID player, String backend, ServerConnection connection, byte[] data) {
        if (!backendIngress.admitUnauthenticated(
                player, backend, connection, data.length, now())) return;
        final InternalWire.Frame frame;
        try {
            frame = new InternalWire(secret, backend).decode(data);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        if (!frame.player().equals(player)) return;
        var lease = backendIngress.acquireAuthenticated(player, connection, data.length, now());
        if (lease == null) return;
        try {
            executor.execute(
                    () -> receiveBackend(player, backend, connection, frame, lease));
        } catch (RejectedExecutionException rejected) {
            lease.close();
        }
    }

    private void enqueueClient(UUID player, byte[] data) {
        var lease = clientIngress.acquire(player, data.length, now());
        if (lease == null) return;
        final byte[] bytes;
        try {
            bytes = data.clone();
        } catch (RuntimeException | Error failure) {
            lease.close();
            throw failure;
        }
        try {
            executor.execute(
                    () -> {
                        try {
                            receiveClient(player, bytes);
                        } finally {
                            lease.close();
                        }
                    });
        } catch (RejectedExecutionException rejected) {
            lease.close();
        }
    }

    private void receiveClient(UUID player, byte[] bytes) {
        if (!peers.containsKey(player)) return;
        Wire.Packet packet;
        try {
            packet = Wire.decode(bytes);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        if (uiRelay.fromClient(player, packet)) return;
        boolean enablesPackBatches = packet instanceof Wire.ResourceCatalog catalog
                && catalog.status() == Wire.ResourceCatalog.NATIVE_PACK_BATCHES
                && catalog.epoch() == peers.get(player).epoch
                && !bridge.supportsNativePackBatches(player);
        bridge.receive(player, bytes);
        if (enablesPackBatches && bridge.supportsNativePackBatches(player)) {
            var peer = peers.get(player);
            session(new ExpertBridgeApi.SessionEvent(player, bridge.clients().state(player), peer.epoch, peer.backend));
        }
        if (packet instanceof Wire.AudioBankReady ack) {
            var peer=peers.get(player);
            if(peer!=null && peer.epoch==ack.epoch() && bridge.clients().state(player)==ClientState.ACTIVE
                    && bridge.visuals().version(player)>=10)
                sendBackend(player,peer,InternalWire.VERSION,bytes);
        }
        if (packet instanceof Wire.VisualFeatures features
                && features.version() == bridge.visuals().version(player)
                && bridge.visuals().supported(player)) {
            var peer = peers.get(player);
            session(
                    new ExpertBridgeApi.SessionEvent(
                            player, bridge.clients().state(player), peer.epoch, peer.backend));
        }
        if (packet instanceof Wire.WorldFeatures && bridge.worldVisuals().ready(player)) {
            var peer = peers.get(player);
            session(new ExpertBridgeApi.SessionEvent(player, bridge.clients().state(player), peer.epoch, peer.backend));
        }
    }

    private void receiveBackend(
            UUID player,
            String backend,
            ServerConnection connection,
            InternalWire.Frame frame,
            BackendIngressAdmission.Lease lease) {
        boolean handedOff = false;
        try {
            var peer = peers.get(player);
            if (peer == null
                    || !peer.backend.equals(backend)
                    || connection
                            .getPlayer()
                            .getCurrentServer()
                            .map(
                                    current ->
                                            !current
                                                    .getServerInfo()
                                                    .equals(connection.getServerInfo()))
                            .orElse(true)) return;
            if (frame.kind() == InternalWire.CHALLENGE) {
                respondToChallenge(player, peer, frame);
                return;
            }
            if (!frame.token().equals(peer.token) || !relayKind(frame.kind())) return;
            long receivedAt = now();
            handedOff = true;
            peer.incoming.offer(
                    frame,
                    receivedAt,
                    ordered -> dispatchBackend(player, peer, ordered),
                    lease::close);
            recoverGap(player, peer);
        } finally {
            if (!handedOff) lease.close();
        }
    }

    private void dispatchBackend(UUID player, BackendPeer peer, InternalWire.Frame frame) {
        switch (frame.kind()) {
            case InternalWire.UI -> receiveBackendUi(player, peer, frame.payload());
            case InternalWire.VISUAL -> receiveBackendVisual(player, peer, frame.payload());
            case InternalWire.VISUAL_BATCH -> receiveBackendVisualBatch(player, peer, frame.payload());
            case InternalWire.VERSION -> receiveBackendPackControl(player, peer, frame.payload());
            case InternalWire.WORLD -> receiveBackendWorld(player, peer, frame.payload());
            default -> {
                actions.receive(player, peer, frame.payload());
                if (!peer.synced && frame.kind() == InternalWire.MANIFEST) {
                    peer.synced = true;
                    session(new ExpertBridgeApi.SessionEvent(player, bridge.clients().state(player), peer.epoch, peer.backend));
                }
            }
        }
    }

    private void recoverGap(UUID player, BackendPeer peer) {
        if (!peer.incoming.takeGap()) return;
        log.warn("Backend {} transport frame gap for {}; requesting visual snapshot", peer.backend, player);
        if (peer.synced && peer.epoch != 0)
            sendBackend(player, peer, InternalWire.VERSION, Wire.encode(new Wire.VisualResync(peer.epoch)));
    }

    private static boolean relayKind(int kind) {
        return kind == InternalWire.MANIFEST
                || kind == InternalWire.CONTEXTS
                || kind == InternalWire.VISUAL
                || kind == InternalWire.VISUAL_BATCH
                || kind == InternalWire.VERSION
                || kind == InternalWire.WORLD
                || kind == InternalWire.UI;
    }

    private void respondToChallenge(UUID player, BackendPeer peer, InternalWire.Frame frame) {
        if (frame.sequence() != 0 || frame.payload().length != 0) return;
        if (peer.challenge != null && !peer.challenge.equals(frame.token())) return;
        peer.challenge = frame.token();
        byte[] nonce =
                ByteBuffer.allocate(16)
                        .putLong(peer.challenge.getMostSignificantBits())
                        .putLong(peer.challenge.getLeastSignificantBits())
                        .array();
        sendBackend(player, peer, InternalWire.SYNC, nonce);
    }

    private void receiveBackendUi(UUID player, BackendPeer peer, byte[] payload) {
        try {
            var packet = Wire.decode(payload);
            boolean accepted = uiRelay.fromBackend(player, peer.backend, packet);
            if (Boolean.getBoolean("expertbridge.lab"))
                log.info(
                        "UI_PROXY backend={} type={} epoch={} accepted={}",
                        peer.backend,
                        packet.getClass().getSimpleName(),
                        BackendUiRelay.epoch(packet),
                        accepted);
            if (Boolean.getBoolean("expertbridge.lab") && packet instanceof Wire.UiResult result)
                log.info("UI_PROXY_RESULT outcome={}", result.outcome());
        } catch (IllegalArgumentException invalid) {
            log.warn("Rejected backend UI frame: {}", invalid.getMessage());
        }
    }

    private void receiveBackendPackControl(UUID player, BackendPeer peer, byte[] payload) {
        if (!peer.synced) return;
        try {
            bridge.forwardNativePackControl(player, Wire.decode(payload));
        } catch (IllegalArgumentException invalid) {
            log.warn("Rejected malformed backend pack control");
        }
    }

    private void receiveBackendVisualBatch(UUID player, BackendPeer peer, byte[] payload) {
        final Wire.Packet packet;
        try { packet = Wire.decode(payload); }
        catch (IllegalArgumentException invalid) {
            log.warn("Rejected malformed backend visual batch: {}", invalid.getMessage());
            return;
        }
        if (!(packet instanceof Wire.VisualBatch batch)) {
            log.warn("Rejected invalid backend visual batch type");
            return;
        }
        // All frames execute consecutively on the proxy executor: a backend disconnect cannot
        // leave the proxy between the Put and the adjacent first Lease.
        for (byte[] visual : batch.frames()) receiveBackendVisual(player, peer, visual);
    }

    private void receiveBackendVisual(UUID player, BackendPeer peer, byte[] payload) {
        VisualWire.Frame visual;
        try { visual = VisualWire.decode(payload); }
        catch (IllegalArgumentException invalid) {
            log.warn("Rejected malformed backend visual: {}", invalid.getMessage());
            return;
        }
        if (visual.epoch() != peer.epoch) return;
        try { visualRelay.acceptFrame(player, peer.backend, visual); }
        catch (IllegalArgumentException | IllegalStateException error) {
            if (!(visual.operation() instanceof VisualWire.ResourceChunk chunk) || chunk.index() == 0)
                log.warn("Rejected backend visual: {}", error.getMessage());
            if (visual.operation() instanceof VisualWire.ResourceChunk chunk && chunk.index() == 0) {
                Wire.Packet response = "Backend resource assembly budget".equals(error.getMessage())
                        ? new Wire.ResourceBusy(peer.epoch, chunk.namespace(), chunk.sha256())
                        : new Wire.ResourceReady(peer.epoch, chunk.namespace(), chunk.sha256(), false);
                sendBackend(player, peer, InternalWire.VERSION, Wire.encode(response));
            }
        }
    }

    private void receiveBackendWorld(UUID player, BackendPeer peer, byte[] payload) {
        try {
            worldRelay.accept(player, peer.backend, WorldWire.decode(payload));
        } catch (IllegalArgumentException | IllegalStateException error) {
            log.warn("Rejected backend world visual: {}", error.getMessage());
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private void sendBackend(UUID player, BackendPeer peer, int kind, byte[] bytes) {
        long seq = kind == InternalWire.SYNC ? 0 : ++peer.sent;
        byte[] data =
                new InternalWire(secret, peer.backend)
                        .encode(new InternalWire.Frame(kind, player, peer.token, seq, bytes));
        proxy.getPlayer(player)
                .flatMap(Player::getCurrentServer)
                .filter(c -> c.getServerInfo().getName().equals(peer.backend))
                .ifPresent(c -> c.sendPluginMessage(INTERNAL, data));
    }

    private void input(InputEvent event) {
        var peer = peers.get(event.player());
        if (peer == null) return;
        byte[] raw =
                Wire.encode(
                        new Wire.Input(
                                event.epoch(), event.sequence(), event.action(), event.type()));
        byte[] body = new byte[raw.length + 1];
        body[0] = (byte) (event.synthetic() ? 1 : 0);
        System.arraycopy(raw, 0, body, 1, raw.length);
        sendBackend(event.player(), peer, InternalWire.INPUT, body);
    }

    private void session(ExpertBridgeApi.SessionEvent event) {
        var peer = peers.get(event.player());
        if (peer == null) return;
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(event.state().ordinal());
            out.writeLong(event.epoch());
            out.writeBoolean(bridge.input().supportsContexts(event.player()));
            int visualFlags = bridge.visuals().supported(event.player()) ? 1 | InternalWire.STATE_WIDE_RESOURCE_RELAY : 0;
            if (bridge.supportsNativePackBatches(event.player())) visualFlags |= InternalWire.STATE_NATIVE_PACK_BATCHES;
            out.writeByte(visualFlags);
            peer.epoch = event.epoch();
            uiRelay.session(
                    event.player(),
                    peer.backend,
                    event.epoch(),
                    event.state() == ClientState.ACTIVE);
            worldRelay.session(event.player(), peer.backend, event.epoch(), event.state() == ClientState.ACTIVE);
            sendBackend(event.player(), peer, InternalWire.STATE, bytes.toByteArray());
            if (event.state() == ClientState.ACTIVE && resourceInventories.containsKey(event.player()))
                sendInventory(event.player(), peer, resourceInventories.get(event.player()));
            bridge.clients()
                    .clientVersion(event.player())
                    .ifPresent(
                            version ->
                                    sendBackend(
                                            event.player(),
                                            peer,
                                            InternalWire.VERSION,
                                            Wire.encode(new Wire.Hello(Wire.PROTOCOL, version))));
            for (var features : BackendVisualVersions.announcements(
                    event.epoch(), bridge.visuals().version(event.player())))
                sendBackend(event.player(), peer, InternalWire.VERSION, Wire.encode(features));
            for (var bank : bridge.visuals().audioBanks(event.player()).values())
                sendBackend(event.player(), peer, InternalWire.VERSION,
                        Wire.encode(new Wire.AudioBankReady(event.epoch(),bank,true)));
            if (bridge.worldVisuals().ready(event.player())) {
                sendBackend(event.player(), peer, InternalWire.VERSION,
                        Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                dev.expertbridge.api.WorldVisuals.NATIVE_FORMAT)));
                sendBackend(event.player(), peer, InternalWire.VERSION,
                        Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                dev.expertbridge.core.WorldWire.PROGRAM_RETIREMENT)));
                if (bridge.worldVisuals().blockModels(event.player())) {
                    sendBackend(event.player(), peer, InternalWire.VERSION,
                            Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                    dev.expertbridge.core.WorldWire.BLOCK_MODELS)));
                    // This capability describes the proxy's decoder on the backend link.
                    sendBackend(event.player(), peer, InternalWire.VERSION,
                            Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                    dev.expertbridge.core.WorldWire.BLOCK_FRAME_PALETTE)));
                }
                if (bridge.worldVisuals().blockModelResidency(event.player()))
                    sendBackend(event.player(), peer, InternalWire.VERSION,
                            Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                    dev.expertbridge.core.WorldWire.BLOCK_MODEL_RESIDENCY)));
                if (bridge.worldVisuals().blockAnimations(event.player()))
                    sendBackend(event.player(), peer, InternalWire.VERSION,
                            Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                    dev.expertbridge.core.WorldWire.BLOCK_ANIMATIONS)));
                if (bridge.worldVisuals().blockDetails(event.player()))
                    sendBackend(event.player(), peer, InternalWire.VERSION,
                            Wire.encode(new Wire.WorldFeatures(event.epoch(), dev.expertbridge.api.WorldVisuals.VERSION,
                                    dev.expertbridge.core.WorldWire.BLOCK_DETAILS)));
            }
            uiRelay.features(event.player())
                    .ifPresent(
                            features ->
                                    sendBackend(
                                            event.player(),
                                            peer,
                                            InternalWire.UI,
                                            Wire.encode(features)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void sendInventory(UUID player, BackendPeer peer, List<String> hashes) {
        byte[] inventory = MeshCacheWire.encode(hashes);
        byte[] body = ByteBuffer.allocate(8 + inventory.length).putLong(peer.epoch).put(inventory).array();
        sendBackend(player, peer, InternalWire.RESOURCE_CACHE, body);
    }

    private void download(Player player, ClientState state) {
        boolean ru = player.getEffectiveLocale().getLanguage().equals("ru");
        String version = config.getProperty("client.minimum-version");
        boolean incompatible = state == ClientState.OUTDATED || state == ClientState.INCOMPATIBLE;
        player.sendMessage(
                Component.text(
                        incompatible
                                ? (ru
                                                ? "Твоя версия ExpertBridge несовместима; нужна "
                                                : "Your ExpertBridge version is incompatible; required: ")
                                        + version
                                : (ru
                                                ? "Для дополнительных возможностей сервера нужен ExpertBridge "
                                                : "Additional server features require ExpertBridge ")
                                        + version));
        for (String loader : List.of("fabric", "forge", "neoforge")) {
            String url = config.getProperty("client.download-links." + loader, "");
            if (url.isBlank()) continue;
            try {
                URI uri = URI.create(url);
                if (!"https".equalsIgnoreCase(uri.getScheme())
                        || uri.getHost() == null
                        || uri.getUserInfo() != null) continue;
                player.sendMessage(
                        Component.text(loader).clickEvent(ClickEvent.openUrl(uri.toString())));
            } catch (IllegalArgumentException ignored) {
            }
        }
        player.sendMessage(
                Component.text(
                        ru
                                ? "После установки перезапусти Minecraft. Без мода может быть доступно запасное управление."
                                : "Restart Minecraft after installation. Fallback controls may be available without the mod."));
    }

    @Subscribe
    public void shutdown(ProxyShutdownEvent event) {
        try {
            executor.submit(
                            () -> {
                                var cleanup = new java.util.ArrayList<Runnable>();
                                cleanup.add(worldRelay::close);
                                for (var p : List.copyOf(peers.keySet())) cleanup.add(() -> disconnect(p));
                                cleanup.add(bridge::disconnectAll);
                                cleanup.add(() -> BridgeServices.remove(bridge));
                                RuntimeException failure = null;
                                for (var action : cleanup) {
                                    try { action.run(); }
                                    catch (RuntimeException error) {
                                        if (failure == null) failure = error;
                                        else if (failure != error && failure.getSuppressed().length < 16) failure.addSuppressed(error);
                                    }
                                }
                                if (failure != null) throw failure;
                            })
                    .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("ExpertBridge shutdown", e);
        }
        clientIngress.shutdown();
        backendIngress.shutdown();
        executor.shutdownNow();
    }
}
