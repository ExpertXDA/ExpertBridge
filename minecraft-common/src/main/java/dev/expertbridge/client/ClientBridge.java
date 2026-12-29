package dev.expertbridge.client;

import com.mojang.logging.LogUtils;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.EventType;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.core.Wire;
import dev.expertbridge.core.WorldWire;
import dev.expertbridge.core.VisualSessionCrypto;
import dev.expertbridge.core.MeshCacheWire;
import dev.expertbridge.core.PhysicsWire;

import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Client transport endpoint and lifecycle shared by the loader adapters. */
public final class ClientBridge {
    private static final long VISUAL_INVENTORY_WAIT_MILLIS = 2000;
    private static boolean catalogNegotiated;
    private static boolean visualReadinessBatches;
    public static final Map<ActionId, ActionDefinition> actions = new TreeMap<>();
    public static String network = "";
    public static String server = "";
    public static String origin = "";
    public static ClientState state = ClientState.UNKNOWN;
    public static ActionId capturing;

    private static final ClientRemoteUi REMOTE_UI = new ClientRemoteUi();
    private static final ClientInputRouter INPUT = new ClientInputRouter();
    private static final ClientProfileStore PROFILES = new ClientProfileStore();
    private static final ClientResourceReadiness RESOURCE_READINESS = new ClientResourceReadiness();
    private static final Set<String> sessionTrust = new HashSet<>();

    private static Consumer<byte[]> sender;
    private static final boolean LAB_TRAFFIC = Boolean.getBoolean("expertbridge.lab");
    private static long receivedBytes, sentBytes, inventoryBytes, receivedPackets, sentPackets;

    public static java.util.Map<String, Long> trafficDiagnostics() {
        return java.util.Map.of("rx", receivedBytes, "tx", sentBytes, "inventory", inventoryBytes,
                "receivedPackets", receivedPackets, "sentPackets", sentPackets);
    }
    private static volatile Connection physicalConnection;
    private static long epoch;
    private static long sequence;
    private static long revision = -1;
    private static long joined;
    private static long lastHello;
    private static boolean allowed;
    private static boolean visualAnnounced;
    private static long visualInventoryDeadline;
    private static long inventoryRefreshAt;
    private static byte[] lastInventory;
    private static VisualSessionCrypto visualCrypto, pendingVisualCrypto;
    private static String error = "";

    public static void sender(Consumer<byte[]> transport) {
        sender = !LAB_TRAFFIC || transport == null ? transport : bytes -> {
            sentBytes += bytes.length;
            sentPackets++;
            transport.accept(bytes);
        };
    }

    public static void animationCompatibility(Predicate<String> installed) {
        PlayerAnimationCompat.initialize(installed.test("player_animation_library"));
        CustomModelAnimations.initialize(installed);
        var animators =
                List.of("emotecraft", "player_animation_library", "playeranimator").stream()
                        .filter(installed)
                        .toList();
        if (!animators.isEmpty())
            LogUtils.getLogger()
                    .info(
                            "ExpertBridge Animation API: cooperative native-model composition with {}",
                            animators);
    }

    public static void join() {
        var minecraft = Minecraft.getInstance();
        Connection connection =
                minecraft.getConnection() == null
                        ? null
                        : minecraft.getConnection().getConnection();
        boolean same = physicalConnection == connection;
        if (!same) ClientResourcePacks.connectionOpened();
        var priorTrust = new HashSet<>(sessionTrust);
        disconnect();
        physicalConnection = connection;
        if (same) sessionTrust.addAll(priorTrust);
        var serverData = minecraft.getCurrentServer();
        origin = serverData == null ? "" : serverData.ip.trim().toLowerCase(Locale.ROOT);
        state = ClientState.NEGOTIATING;
        joined = now();
        lastHello = 0;
        PROFILES.load(minecraft, INPUT::loadTiming);
    }

    public static void shutdown() {
        NativeVisualMesh.discardStandby();
        MeshCacheClient.discard();
        ClientSceneExtensions.disconnect();
        ClientCameras.reset();
        ClientSceneMedia.reset();
        ClientCinematics.reset();
        ClientNoticeDisplay.reset();
        ClientActorControl.reset();
        ClientActorCollisions.reset();ClientSceneButtons.reset();ClientActionPicks.reset();
        ClientAvatars.reset();
        ClientAvatarFreeTouchInput.reset();
        resetInput();
        if (epoch != 0) send(new Wire.Reset(epoch));
        PROFILES.shutdown();
    }

    public static void departure() {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            // Fabric may deliver channelInactive on Netty. GPU texture disposal and
            // entity maps must share the render thread with frame extraction.
            Connection departing = physicalConnection;
            minecraft.execute(() -> {
                // A queued departure from an older connection cannot clear a new join.
                if (physicalConnection == departing) departure();
            });
            return;
        }
        Connection connection = physicalConnection;
        boolean same = connection != null && connection.isConnected();
        var priorTrust = new HashSet<>(sessionTrust);
        disconnect();
        if (same) {
            physicalConnection = connection;
            sessionTrust.addAll(priorTrust);
        }
    }

    public static void disconnect() {
        REMOTE_UI.disconnect();
        resetVisuals(0);
        resetInput();
        INPUT.clearContexts();
        actions.clear();
        PROFILES.clearOverrides();
        state = ClientState.UNKNOWN;
        allowed = false;
        INPUT.cancelCapture();
        epoch = 0;
        revision = -1;
        sequence = 0;
        network = "";
        server = "";
        origin = "";
        PROFILES.unload();
        sessionTrust.clear();
        physicalConnection = null;
    }

    public static void receive(byte[] bytes) {
        if (LAB_TRAFFIC) {
            receivedBytes += bytes.length;
            receivedPackets++;
        }
        final Wire.Packet packet;
        try {
            packet = Wire.decode(bytes);
        } catch (IllegalArgumentException invalid) {
            return;
        }

        switch (packet) {
            case Wire.PackExpectation expectation -> {
                if (active() && expectation.epoch() == epoch && visualCrypto != null && catalogNegotiated)
                    ClientResourcePacks.expectVanilla(expectation.id());
            }
            case Wire.NativePackBatch batch -> {
                if (active() && batch.epoch() == epoch && visualCrypto != null && catalogNegotiated)
                    ClientResourcePacks.sealVanillaBatch(batch.packs());
            }
            case Wire.ResourceCatalog catalog -> {
                if (active() && catalog.epoch() == epoch && visualCrypto != null) {
                    switch (catalog.status()) {
                        case Wire.ResourceCatalog.CAPABILITY -> catalogNegotiated = true;
                        case Wire.ResourceCatalog.VISUAL_READY_BATCHES -> visualReadinessBatches = true;
                        case Wire.ResourceCatalog.INITIAL_OPEN -> ClientResourcePacks.openInitialEnrollment();
                        case Wire.ResourceCatalog.INITIAL_SEALED -> ClientResourcePacks.sealInitialEnrollment();
                        case Wire.ResourceCatalog.PREPARE -> {
                            if (catalogNegotiated) ClientResourcePacks.plan(catalog.namespace(), catalog.hash());
                        }
                        default -> { }
                    }
                }
            }
            case Wire.PhysicsData physics -> {
                try {
                    if (PhysicsWire.decode(physics.payload()) instanceof PhysicsWire.Features feature) ClientPhysics.offer(feature);
                } catch (IllegalArgumentException invalid) { }
            }
            case Wire.AvatarConstraintData peer -> ClientAvatarPeerControl.receive(peer.payload());
            case Wire.FreeTouchData touch -> ClientAvatarFreeTouchInput.receive(touch.payload());
            case Wire.AvatarContactData contact -> ClientAvatarContactInput.receive(contact.payload());
            case Wire.AvatarData avatar -> ClientAvatars.receive(avatar.payload());
            case Wire.ActionPickData picked -> ClientActionPicks.receive(picked.payload());
            case Wire.SceneButtonData buttons -> ClientSceneButtons.receive(buttons.payload());
            case Wire.ActorCollisionData collision -> ClientActorCollisions.receive(collision.payload());
            case Wire.ActorControlData actor -> ClientActorControl.receive(actor.payload());
            case Wire.ClientNoticeData notice -> ClientNoticeDisplay.receive(notice.payload());
            case Wire.SceneMediaData media -> ClientSceneMedia.receive(media.payload());
            case Wire.CinematicData cinematic -> ClientCinematics.receive(cinematic.payload());
            case Wire.CameraData camera -> ClientCameras.receive(camera.payload());
            case Wire.Probe ignored -> probe();
            case Wire.Welcome welcome -> welcome(welcome);
            case Wire.UiFeatures features -> REMOTE_UI.features(features);
            case Wire.UiResult result -> REMOTE_UI.result(result);
            case Wire.UiClose close -> REMOTE_UI.remoteClose(close);
            case Wire.VisualCryptoAccept accept -> acceptVisualCrypto(accept);
            case Wire.VisualEncrypted encrypted -> {
                if (active() && encrypted.epoch() == epoch && visualCrypto != null) {
                    try {
                        byte[] clear = visualCrypto.open(encrypted.bytes());
                        if (clear.length > 0 && (clear[0] & 0xff) == dev.expertbridge.core.MultimediaControl.TYPE) receiveMultimedia(clear);
                        else receiveProtectedVisual(Wire.decode(clear));
                    }
                    catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
                        beginVisualCrypto();
                    }
                }
            }

            case Wire.AudioBankRequest request -> {
                if (active() && request.epoch()==epoch) ClientAudioBank.request(epoch);
            }
            case Wire.Contexts contexts -> {
                if (contexts.epoch() == epoch) INPUT.contexts(contexts.contexts());
            }
            case Wire.Manifest manifest -> manifest(manifest);
            case Wire.Reset reset -> {
                if (reset.epoch() == epoch) resetInput();
            }
            default -> {}
        }
    }

    private static void probe() {
        REMOTE_UI.reset();
        resetVisuals(0, retainStandaloneBlockModels());
        resetInput();
        actions.clear();
        state = ClientState.NEGOTIATING;
        allowed = false;
        revision = -1;
        hello();
    }

    private static void welcome(Wire.Welcome packet) {
        ClientSceneExtensions.disconnect();
        REMOTE_UI.reset();
        resetInput();
        PROFILES.clearOverrides();
        RESOURCE_READINESS.clear();
        visualReadinessBatches = false;
        epoch = packet.epoch();
        ClientVisuals.reset(epoch);
        ClientAnimations.reset(epoch);
        if (retainStandaloneBlockModels() && network.equals(packet.network()) && server.equals(packet.server()))
            ClientWorldVisuals.recover(epoch);
        else ClientWorldVisuals.reset(epoch);
        ClientCameras.reset();
        ClientSceneMedia.reset();
        ClientCinematics.reset();
        ClientNoticeDisplay.reset();
        ClientActorControl.reset();
        ClientActorCollisions.reset();ClientSceneButtons.reset();ClientActionPicks.reset();
        ClientAvatars.reset();
        ClientAvatarFreeTouchInput.reset();
        visualAnnounced = false;
        visualInventoryDeadline = 0;
        inventoryRefreshAt = 0;
        visualCrypto = null;
        pendingVisualCrypto = null;
        network = packet.network();
        server = packet.server();
        actions.clear();
        sequence = 0;
        revision = -1;
        allowed = false;
        state = ClientState.CONSENT_PENDING;
    }

    private static void manifest(Wire.Manifest packet) {
        if (packet.epoch() != epoch || packet.revision() <= revision) return;
        var next = new TreeMap<>(actions);
        if (packet.snapshot()) next.clear();
        for (var id : packet.removes()) next.remove(id);
        for (var action : packet.upserts()) next.put(action.id(), action);
        if (next.size() > 128) return;

        resetInput();
        actions.clear();
        actions.putAll(next);
        revision = packet.revision();
        if (!allowed) return;

        state = ClientState.ACTIVE;
        rebind();
        send(new Wire.Ack(epoch, revision));
        announceVisualsIfNeeded();
    }

    private static void announceVisualsIfNeeded() {
        if (visualAnnounced) return;
        beginVisualCrypto();
        visualAnnounced = true;
    }

    private static void beginVisualCrypto() {
        if (!active() || pendingVisualCrypto != null) return;
        visualReadinessBatches = false;
        RESOURCE_READINESS.clear();
        ClientMultimedia.reset();
        visualInventoryDeadline = 0;
        pendingVisualCrypto = new VisualSessionCrypto();
        send(new Wire.VisualCryptoOffer(epoch, pendingVisualCrypto.publicKey()));
    }

    private static void receiveMultimedia(byte[] clear) throws java.security.GeneralSecurityException {
        dev.expertbridge.core.MultimediaControl.Message message;
        try { message = dev.expertbridge.core.MultimediaControl.decode(clear); }
        catch (IllegalArgumentException invalid) { return; }
        if (message.epoch() != epoch) return;
        switch (message) {
            case dev.expertbridge.core.MultimediaControl.Hello hello -> {
                ClientMultimedia.hello(hello.epoch());
                sendMultimediaPreference();
            }
            case dev.expertbridge.core.MultimediaControl.Endpoint endpoint -> {
                var connection = physicalConnection;
                if (connection != null && connection.getRemoteAddress() instanceof java.net.InetSocketAddress address)
                    ClientMultimedia.endpoint(endpoint, address.getAddress());
            }
            case dev.expertbridge.core.MultimediaControl.Stop stop -> ClientMultimedia.stop(stop);
            case dev.expertbridge.core.MultimediaControl.AudioStatus status -> ClientMultimedia.audioStatus(status);
            case dev.expertbridge.core.MultimediaControl.Preference ignored -> { }
        }
    }

    static void sendMultimediaPreference() {
        if (!active() || visualCrypto == null || !ClientMultimedia.available()) return;
        try {
            var preference = new dev.expertbridge.core.MultimediaControl.Preference(epoch, ClientMultimedia.preferred());
            send(new Wire.VisualEncrypted(epoch, visualCrypto.seal(dev.expertbridge.core.MultimediaControl.encode(preference))));
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
            beginVisualCrypto();
        }
    }

    private static void acceptVisualCrypto(Wire.VisualCryptoAccept accept) {
        if (!active() || accept.epoch() != epoch || pendingVisualCrypto == null) return;
        try {
            pendingVisualCrypto.establish(accept.publicKey(), epoch);
            visualCrypto = pendingVisualCrypto;
            lastInventory = null;
            inventoryRefreshAt = 0;
            pendingVisualCrypto = null;
            send(new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.VISUAL_READY_BATCHES));
            if (ClientResourcePacks.supportsNativePackBatches())
                send(new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.NATIVE_PACK_BATCHES));
            var crypto = visualCrypto;
            long acceptedEpoch = epoch;
            visualInventoryDeadline = now() + VISUAL_INVENTORY_WAIT_MILLIS;
            ClientVisuals.cacheInventory(cacheScope(), hashes -> {
                if (active() && epoch == acceptedEpoch && visualCrypto == crypto) advertiseVisualInventory(hashes);
            });
        } catch (java.security.GeneralSecurityException invalid) { pendingVisualCrypto = null; }
    }

    private static void advertiseVisualInventory(List<String> hashes) {
        boolean initial = visualInventoryDeadline != 0;
        if (!initial && hashes.isEmpty()) return;
        if (!sendInventory(hashes) || !initial) return;
        visualInventoryDeadline = 0;
        for (int version = Visuals.VERSION; version >= 13; version--)
            send(new Wire.VisualFeatures(epoch, version));
        REMOTE_UI.announceIfNeeded();
        for (int schema = Animations.SCHEMA; schema >= Animations.MIN_SCHEMA; schema--)
            send(new Wire.AnimationFeatures(epoch, schema));
        send(new Wire.AvatarData(dev.expertbridge.core.AvatarWire.encode(new dev.expertbridge.core.AvatarWire.Features(epoch,ClientAvatars.SUPPORT))));
        send(new Wire.ActionPickData(dev.expertbridge.core.ActionPickWire.encode(new dev.expertbridge.core.ActionPickWire.Features(epoch,dev.expertbridge.api.ActionPicks.VERSION))));
        send(new Wire.SceneButtonData(dev.expertbridge.core.SceneButtonWire.encode(new dev.expertbridge.core.SceneButtonWire.Control(new dev.expertbridge.core.ActorCollisionWire.Features(epoch,dev.expertbridge.api.SceneButtons.VERSION),0))));
        send(new Wire.ActorCollisionData(dev.expertbridge.core.ActorCollisionWire.encode(new dev.expertbridge.core.ActorCollisionWire.Features(epoch,dev.expertbridge.api.ActorCollisions.VERSION))));
        send(new Wire.ActorControlData(dev.expertbridge.core.ActorControlWire.encode(new dev.expertbridge.core.ActorControlWire.Features(epoch,dev.expertbridge.api.ActorControl.VERSION))));
        send(new Wire.AvatarConstraintData(dev.expertbridge.core.AvatarConstraintWire.encode(new dev.expertbridge.core.AvatarConstraintWire.Features(epoch,dev.expertbridge.api.AvatarConstraints.VERSION))));
        send(new Wire.AvatarContactData(dev.expertbridge.core.AvatarContactWire.encode(new dev.expertbridge.core.AvatarContactWire.Features(epoch,ClientAvatarContactInput.supported()?dev.expertbridge.api.AvatarContacts.VERSION:0))));
        send(new Wire.FreeTouchData(dev.expertbridge.core.FreeTouchWire.encode(new dev.expertbridge.core.FreeTouchWire.Features(epoch,ClientAvatarFreeTouchInput.supported()?dev.expertbridge.api.AvatarFreeTouches.ADVERTISED_VERSION:0))));
        ClientNoticeDisplay.announce();
        send(new Wire.SceneMediaData(dev.expertbridge.core.SceneMediaWire.encode(new dev.expertbridge.core.SceneMediaWire.Features(epoch,dev.expertbridge.api.SceneMedia.VERSION))));
        ClientCinematics.announce();
        send(new Wire.CameraData(dev.expertbridge.core.CameraWire.encode(new dev.expertbridge.core.CameraWire.Features(epoch, dev.expertbridge.api.Cameras.ADVERTISED_VERSION))));
        send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT));
        if (Minecraft.getInstance().level != null) {
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, dev.expertbridge.api.PlayerImprint.FEATURE));
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.PROGRAM_RETIREMENT));
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS));
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.BLOCK_ANIMATIONS));
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.BLOCK_DETAILS));
            send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.BLOCK_FRAME_PALETTE));
        }
    }

    private static boolean sendInventory(java.util.Collection<String> hashes) {
        if (visualCrypto == null) return false;
        try {
            byte[] inventory = MeshCacheWire.encode(hashes);
            if (java.util.Arrays.equals(lastInventory, inventory)) return true;
            send(new Wire.VisualEncrypted(epoch, visualCrypto.seal(inventory)));
            lastInventory = inventory;
            if (LAB_TRAFFIC) inventoryBytes += inventory.length;
            return true;
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
            beginVisualCrypto();
            return false;
        }
    }

    public static void resourceReady(String namespace, String hash, boolean success) {
        if (!active() || visualCrypto == null) return;
        try {
            var ready = new Wire.ResourceReady(epoch, namespace, hash, success);
            send(new Wire.VisualEncrypted(epoch, visualCrypto.seal(Wire.encode(ready))));
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) { beginVisualCrypto(); }
    }

    static void sendPhysics(PhysicsWire.Message packet) {
        if (!active() || visualCrypto == null || packet.epoch() != epoch) return;
        try {
            byte[] payload = Wire.encode(new Wire.PhysicsData(PhysicsWire.encode(packet)));
            send(new Wire.VisualEncrypted(epoch, visualCrypto.seal(payload)));
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
            beginVisualCrypto();
        }
    }

    static void reportCatalog(String namespace, String hash, boolean ready, int definitions) {
        if (!active() || visualCrypto == null || !catalogNegotiated) return;
        if (Boolean.getBoolean("expertbridge.lab"))
            LogUtils.getLogger().info("BRIDGE_CATALOG namespace={} hash={} resident={} chunks={} references={} definitions={} diagnostics={}",
                    namespace, hash, ready, ClientResourceBundle.chunksReceived, ClientResourceBundle.referencesReceived,
                    definitions, NativeVisualMesh.diagnostics());
        try {
            byte[] data = Wire.encode(new Wire.ResourceCatalog(epoch, namespace, hash, ready ? 1 : 2));
            send(new Wire.VisualEncrypted(epoch, visualCrypto.seal(data)));
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
            beginVisualCrypto();
        }
    }

    static void queueResourceInventoryRefresh() {
        // Multiple archives can complete in one login burst. Send one authenticated
        // snapshot of the final inventory, with an upper bound on the delay.
        if (inventoryRefreshAt == 0) inventoryRefreshAt = now() + 200;
    }

    public static void refreshResourceInventory() {
        inventoryRefreshAt = 0;
        if (!active() || visualCrypto == null) return;
        var crypto = visualCrypto;
        long currentEpoch = epoch;
        String cacheScope = cacheScope();
        ClientVisuals.cacheInventory(cacheScope, hashes -> {
            if (active() && epoch == currentEpoch && visualCrypto == crypto) sendInventory(hashes);
        });
    }

    static boolean resyncVisuals(boolean reloadMeshes) {
        if (!ClientVisuals.resyncDue()) return false;
        var inventory = MeshCacheClient.meshResyncInventory(cacheScope(), reloadMeshes);
        if (Boolean.getBoolean("expertbridge.lab"))
            LogUtils.getLogger().info("BRIDGE_VISUAL_RESYNC reloadMeshes={} cachedReferences={}",
                    reloadMeshes, inventory.size());
        // Explicit resync is a request to repeat the authoritative snapshot.
        lastInventory = null;
        inventoryRefreshAt = 0;
        if (!sendInventory(inventory)) return false;
        send(new Wire.VisualResync(epoch));
        return true;
    }

    private static void receiveProtectedVisual(Wire.Packet packet) {
        if (packet instanceof Wire.UiChunk chunk) {
            REMOTE_UI.snapshot(chunk);
        } else if (packet instanceof Wire.AnimationData animation) {
            ClientAnimations.receive(animation);
        } else if (packet instanceof Wire.VisualData visuals) {
            if (!ClientVisuals.receive(visuals.payload())) resyncVisuals(true);
        } else if (packet instanceof Wire.WorldData world) {
            ClientWorldVisuals.receive(world.payload());
        } else if (packet instanceof Wire.PhysicsData physics) {
            try { ClientPhysics.receive(PhysicsWire.decode(physics.payload())); }
            catch (IllegalArgumentException invalid) { }
        } else if (packet instanceof Wire.VisualBatch batch) {
            for (byte[] frame : batch.frames()) {
                if (!ClientVisuals.receive(frame)) { resyncVisuals(true); break; }
            }
        }
    }

    public static void consent(int choice) {
        if (choice != 0 && active()) return;
        if (choice == 0) {
            REMOTE_UI.reset();
            ClientSceneExtensions.disconnect();
            RESOURCE_READINESS.clear();
            visualReadinessBatches = false;
            ClientVisuals.reset(epoch);
            NativeVisualMesh.discardStandby();
            MeshCacheClient.discard();
            ClientAnimations.reset(epoch);
            ClientWorldVisuals.reset(epoch);
        ClientCameras.reset();
        ClientSceneMedia.reset();
        ClientCinematics.reset();
        ClientNoticeDisplay.reset();
        ClientActorControl.reset();
        ClientActorCollisions.reset();ClientSceneButtons.reset();ClientActionPicks.reset();
        ClientAvatars.reset();
        ClientAvatarFreeTouchInput.reset();
            visualAnnounced = false;
            visualInventoryDeadline = 0;
            inventoryRefreshAt = 0;
            visualCrypto = null;
            pendingVisualCrypto = null;
        }
        if (!PROFILES.ready() || state == ClientState.UNKNOWN) return;
        submitConsent(choice);
        Minecraft.getInstance().setScreen(null);
    }

    private static void submitConsent(int choice) {
        resetInput();
        allowed = choice != 0;
        if (allowed) sessionTrust.add(trustKey());
        else sessionTrust.remove(trustKey());
        send(new Wire.Consent(epoch, allowed));
        state = allowed ? ClientState.CONSENT_PENDING : ClientState.DENIED;
        if (choice != 1) PROFILES.saveTrust(choice == 2);
    }

    public static void revoke() {
        REMOTE_UI.reset();
        if (!PROFILES.ready()) return;
        resetVisuals(epoch);
        sessionTrust.remove(trustKey());
        resetInput();
        send(new Wire.Consent(epoch, false));
        allowed = false;
        state = ClientState.DENIED;
        PROFILES.saveTrust(false);
    }

    public static void tick() {
        NativeVisualMesh.expireStandby();
        MeshCacheClient.expire();
        ClientWorldVisuals.expireStandby();
        var minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            if (state != ClientState.UNKNOWN) departure();
            return;
        }
        if (origin.isEmpty() && minecraft.getCurrentServer() != null) {
            origin = minecraft.getCurrentServer().ip.trim().toLowerCase(Locale.ROOT);
        }
        long now = now();
        ClientAnimations.tick();
        ClientWorldVisuals.tick();
        ClientPhysics.tick(minecraft);
        ClientMultimedia.tick(minecraft);
        ClientCameras.tick();
        ClientSceneMedia.tick();
        ClientCinematics.tick(minecraft);
        ClientActorControl.tick();
        ClientActorCollisions.tick();ClientSceneButtons.tick();
        ClientAvatars.tick();
        ClientAvatarFreeTouchInput.tick();
        REMOTE_UI.tick(now);
        retryHello(now);
        // A cold or busy cache can publish its verified hashes after the channel is available.
        if (visualInventoryDeadline != 0 && now >= visualInventoryDeadline && active()) advertiseVisualInventory(List.of());
        if (inventoryRefreshAt != 0 && now >= inventoryRefreshAt) refreshResourceInventory();
        showConsent(minecraft);
        INPUT.tick(minecraft, now);
        if (sender != null && active()) {
            var ready = RESOURCE_READINESS.poll(now, visualReadinessBatches);
            if (ready != null) sender.accept(Wire.encode(ready));
        }
    }

    private static void retryHello(long now) {
        long sinceJoin = now - joined;
        if (state == ClientState.NEGOTIATING
                && sinceJoin > 500
                && now - lastHello > 1000
                && sinceJoin < 5000) {
            lastHello = now;
            hello();
        }
    }

    private static void showConsent(Minecraft minecraft) {
        if (state == ClientState.CONSENT_PENDING
                && !allowed
                && PROFILES.ready()
                && !origin.isEmpty()
                && revision >= 0) {
            if (PROFILES.trusted() || sessionTrust.contains(trustKey())) submitConsent(1);
            else if (minecraft.screen == null) minecraft.setScreen(new BridgeScreen(true));
        }
    }

    private static void hello() {
        // The v1 handshake on released 2.x servers rejects unknown product majors.
        // Optional v3 services are negotiated independently after the base connection is active.
        String compatibilityVersion = dev.expertbridge.core.ModVersion.clientHelloVersion(ClientBuild.VERSION);
        send(new Wire.Hello(Wire.PROTOCOL, compatibilityVersion));
    }

    private static String trustKey() {
        return origin + "\0" + network;
    }

    private static void resetVisuals(long epoch) {
        resetVisuals(epoch, false);
    }

    private static boolean retainStandaloneBlockModels() {
        var listener = Minecraft.getInstance().getConnection();
        return network.equals("standalone") && sessionTrust.contains(trustKey())
                && listener != null && physicalConnection == listener.getConnection();
    }

    private static void resetVisuals(long epoch, boolean keepBlockModels) {
        ClientSceneExtensions.disconnect();
        ClientMultimedia.reset();
        RESOURCE_READINESS.clear();
        catalogNegotiated = false;
        visualReadinessBatches = false;
        visualAnnounced = false;
        visualInventoryDeadline = 0;
        inventoryRefreshAt = 0;
        visualCrypto = null;
        pendingVisualCrypto = null;
        ClientVisuals.reset(epoch);
        ClientAnimations.reset(epoch);
        if (keepBlockModels) ClientWorldVisuals.recover(epoch);
        else ClientWorldVisuals.reset(epoch);
        ClientPhysics.reset();
        ClientCameras.reset();
        ClientSceneMedia.reset();
        ClientCinematics.reset();
        ClientNoticeDisplay.reset();
        ClientActorControl.reset();
        ClientActorCollisions.reset();ClientSceneButtons.reset();ClientActionPicks.reset();
        ClientAvatars.reset();
        ClientAvatarFreeTouchInput.reset();
    }

    static void animationRefresh() {
        if (active()) send(new Wire.AnimationRefresh(epoch));
    }

    static void animationAssetState(String hash, boolean ready) {
        if (active()) send(new Wire.AnimationAssetReady(epoch, hash, ready));
    }

    static void sendInput(ActionId action, EventType type) {
        if(active()){long current=sequence++;if(!ClientActionPicks.send(action,type,epoch,current))send(new Wire.Input(epoch,current,action,type));}
    }

    static void send(Wire.Packet packet) {
        if (sender != null && Minecraft.getInstance().getConnection() != null) {
            if (!RESOURCE_READINESS.enqueue(packet)) sender.accept(Wire.encode(packet));
        }
    }

    static boolean active() {
        return allowed && state == ClientState.ACTIVE;
    }

    static boolean visualFeaturesAdvertised() {
        return visualCrypto != null && pendingVisualCrypto == null && visualInventoryDeadline == 0;
    }

    static String cacheScope() {
        return active() ? trustKey() : "";
    }

    static long epoch() {
        return epoch;
    }

    static long now() {
        return System.nanoTime() / 1_000_000;
    }

    static void resetInput() {
        INPUT.reset();
    }

    public static boolean uiEnabled() {
        return REMOTE_UI.enabled();
    }

    public static void uiEnabled(boolean enabled) {
        REMOTE_UI.enabled(enabled);
    }

    public static void inventoryOpened(Object screen) {
        REMOTE_UI.inventoryOpened(screen);
    }

    public static void inventoryClosed(UUID context) {
        REMOTE_UI.inventoryClosed(context);
    }

    public static void uiClose(UUID session) {
        REMOTE_UI.close(session);
    }

    public static void uiSend(Wire.Packet packet) {
        REMOTE_UI.send(packet);
    }

    static void resetControlCapture() {
        INPUT.reset();
        INPUT.cancelCapture();
    }

    public static boolean routeKey(int key, int action) {
        return routeKey(key, action, 0);
    }

    public static boolean routeKey(int key, int action, int modifiers) {
        return INPUT.routeKey(key, action, modifiers);
    }

    public static boolean scroll(double delta) {
        return INPUT.scroll(delta);
    }

    public static void key(int key, int action) {
        INPUT.key(key, action);
    }

    public static void rebind() {
        if (PROFILES.ready()) INPUT.rebind();
    }

    public static List<Integer> binding(ActionDefinition action) {
        return PROFILES.binding(action);
    }

    public static boolean hidden(ActionDefinition action) {
        return PROFILES.hidden(action);
    }

    public static void bind(ActionDefinition action, List<Integer> keys) {
        PROFILES.bind(action, keys);
    }

    public static void hide(ActionDefinition action) {
        PROFILES.hide(action);
    }

    public static void reset(ActionDefinition action) {
        PROFILES.reset(action);
    }

    public static String error() {
        return error;
    }

    static void recordError(String message) {
        error = message;
    }

    public static String keyName(int key) {
        return ClientInputRouter.keyName(key);
    }

    public static ActionDefinition.Text label(ActionDefinition action) {
        return ClientInputRouter.label(action);
    }

    public static String conflicts(ActionDefinition action) {
        return ClientInputRouter.conflicts(action);
    }

    public static Component text(String key, Object... args) {
        return Component.translatable("expertbridge." + key, args);
    }
}
