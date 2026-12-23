package dev.expertbridge.core;

import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.Visuals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EncryptedVisualTransportTest {
    @Test void readinessBatchesRequireCurrentNegotiationAndKeepExactAcknowledgementsBounded() throws Exception {
        var packets = new ArrayList<Wire.Packet>();
        var viewer = UUID.randomUUID();
        var now = new java.util.concurrent.atomic.AtomicLong(1000);
        var bridge = new BridgeServer("net", "backend", ModVersion.DEFAULT_CLIENT_MINIMUM, 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID id, byte[] payload) { packets.add(Wire.decode(payload)); }
                    public void warn(UUID id, ClientState state) {}
                }, now::get, error -> { throw error; });
        bridge.connect(viewer);
        bridge.receive(viewer, Wire.encode(new Wire.Hello(Wire.PROTOCOL, ModVersion.clientHelloVersion("5.0.0"))));
        long epoch = assertInstanceOf(Wire.Welcome.class, packets.getFirst()).epoch();
        bridge.receive(viewer, Wire.encode(new Wire.Consent(epoch, true)));
        var manifest = packets.reversed().stream().filter(Wire.Manifest.class::isInstance)
                .map(Wire.Manifest.class::cast).findFirst().orElseThrow();
        bridge.receive(viewer, Wire.encode(new Wire.Ack(epoch, manifest.revision())));
        var client = new VisualSessionCrypto();
        int acceptedAt = packets.size();
        bridge.receive(viewer, Wire.encode(new Wire.VisualCryptoOffer(epoch, client.publicKey())));
        client.establish(assertInstanceOf(Wire.VisualCryptoAccept.class, packets.get(acceptedAt)).publicKey(), epoch);
        bridge.receive(viewer, Wire.encode(new Wire.VisualFeatures(epoch, 13)));

        var asset = VisualMeshStreamTest.asset();
        bridge.visuals().register(asset);
        assertTrue(bridge.visuals().prepare(viewer, asset.id()));
        packets.clear();
        bridge.tick();
        VisualWire.Prepare prepared = null;
        for (var packet : packets) {
            if (!(packet instanceof Wire.VisualEncrypted encrypted)) continue;
            if (!(Wire.decode(client.open(encrypted.bytes())) instanceof Wire.VisualBatch batch)) continue;
            for (var frame : batch.frames())
                if (VisualWire.decode(frame).operation() instanceof VisualWire.Prepare request) prepared = request;
        }
        assertNotNull(prepared);
        var ready = new Wire.VisualAssetReady(epoch, prepared.asset(), prepared.hash(), prepared.request(), true);
        var batch = new Wire.VisualReadyBatch(epoch, List.of(ready));
        assertEquals(batch, Wire.decode(Wire.encode(batch)));
        assertThrows(IllegalArgumentException.class, () -> new Wire.VisualReadyBatch(epoch, List.of(ready, ready)));
        assertThrows(IllegalArgumentException.class, () -> new Wire.VisualReadyBatch(epoch + 1, List.of(ready)));
        var oversized = Wire.encode(batch);
        oversized[9] = 17;
        assertThrows(IllegalArgumentException.class, () -> Wire.decode(oversized));

        bridge.receive(viewer, Wire.encode(batch));
        assertFalse(bridge.visuals().ready(viewer, asset.id()));
        var capability = new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.VISUAL_READY_BATCHES);
        bridge.receive(viewer, Wire.encode(capability));
        assertEquals(capability, packets.getLast());
        var stale = new Wire.VisualAssetReady(epoch, prepared.asset(), prepared.hash(), prepared.request() + 1, true);
        bridge.receive(viewer, Wire.encode(new Wire.VisualReadyBatch(epoch, List.of(stale))));
        assertFalse(bridge.visuals().ready(viewer, asset.id()));
        var noise = new ArrayList<Wire.VisualAssetReady>();
        for (int i = 0; i < 16; i++) noise.add(new Wire.VisualAssetReady(epoch,
                new dev.expertbridge.api.ActionId("consumer:unknown/" + i), ready.hash(), 1, true));
        byte[] pressure = Wire.encode(new Wire.VisualReadyBatch(epoch, noise));
        for (int i = 0; i < 23; i++) bridge.receive(viewer, pressure);
        bridge.receive(viewer, Wire.encode(new Wire.VisualReadyBatch(epoch, noise.subList(0, 15))));
        bridge.receive(viewer, Wire.encode(batch));
        assertFalse(bridge.visuals().ready(viewer, asset.id()));
        now.addAndGet(1000);
        bridge.receive(viewer, Wire.encode(batch));
        assertTrue(bridge.visuals().ready(viewer, asset.id()));
    }

    @Test void nativePackBatchUsesOffersFromTheCurrentNegotiatedSession() {
        var packets = new ArrayList<Wire.Packet>();
        UUID viewer = UUID.randomUUID();
        var bridge = new BridgeServer("named-bridge", "backend", ModVersion.DEFAULT_CLIENT_MINIMUM, 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID id, byte[] payload) { packets.add(Wire.decode(payload)); }
                    public void warn(UUID id, ClientState state) {}
                }, () -> 1000L, error -> { throw error; });
        bridge.connect(viewer);
        bridge.receive(viewer, Wire.encode(new Wire.Hello(Wire.PROTOCOL, ModVersion.clientHelloVersion("5.0.0"))));
        long epoch = assertInstanceOf(Wire.Welcome.class, packets.getFirst()).epoch();
        bridge.receive(viewer, Wire.encode(new Wire.Consent(epoch, true)));
        var manifest = packets.reversed().stream().filter(Wire.Manifest.class::isInstance)
                .map(Wire.Manifest.class::cast).findFirst().orElseThrow();
        bridge.receive(viewer, Wire.encode(new Wire.Ack(epoch, manifest.revision())));
        bridge.receive(viewer, Wire.encode(new Wire.VisualCryptoOffer(epoch, new VisualSessionCrypto().publicKey())));
        bridge.receive(viewer, Wire.encode(new Wire.VisualFeatures(epoch, 13)));

        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        bridge.resourceProfiles().provider("ordinary").packOffered(viewer,
                new dev.expertbridge.api.ResourceProfiles.OrdinaryPack(first, "a".repeat(40)));
        assertTrue(bridge.visuals().expectVanillaPack(viewer, second));
        var expected = new Wire.NativePackBatch(epoch, List.of(first, second));
        bridge.receive(viewer, Wire.encode(new Wire.ResourceCatalog(epoch + 1, "", "", Wire.ResourceCatalog.NATIVE_PACK_BATCHES)));
        bridge.finishNativePackBatch(viewer);
        assertFalse(packets.contains(expected));
        bridge.receive(viewer, Wire.encode(new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.NATIVE_PACK_BATCHES)));
        bridge.finishNativePackBatch(viewer);
        assertEquals(expected, packets.getLast());
        bridge.finishNativePackBatch(viewer);
        assertEquals(1, Collections.frequency(packets, expected));
        assertThrows(IllegalArgumentException.class, () -> new Wire.NativePackBatch(epoch, List.of(second, second)));

        packets.clear();
        bridge.forwardNativePackControl(viewer, new Wire.NativePackBatch(epoch + 1, List.of(first)));
        bridge.forwardNativePackControl(viewer, new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.INITIAL_SEALED));
        assertTrue(packets.isEmpty());
        var expectation = new Wire.PackExpectation(epoch, first);
        bridge.forwardNativePackControl(viewer, expectation);
        bridge.forwardNativePackControl(viewer, expected);
        assertEquals(List.of(expectation, expected), packets);
        bridge.switchBackend(viewer, "two");
        packets.clear();
        bridge.forwardNativePackControl(viewer, expected);
        assertTrue(packets.isEmpty());
    }

    @Test void backendOnlySealsOffersForTheCurrentCapableViewer() {
        UUID viewer = UUID.randomUUID(), token = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one");
        var sent = new ArrayList<InternalWire.Frame>();
        var remote = new RemoteApi("one", secret, (id, data) -> sent.add(wire.decode(data)), error -> { throw error; });
        remote.join(viewer);
        UUID challenge = sent.getFirst().token();
        byte[] nonce = java.nio.ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits())
                .putLong(challenge.getLeastSignificantBits()).array();
        remote.receive(viewer, wire.encode(new InternalWire.Frame(InternalWire.SYNC, viewer, token, 0, nonce)));
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        remote.receive(viewer, wire.encode(new InternalWire.Frame(InternalWire.STATE, viewer, token, 1, packState(7, false))));
        assertFalse(remote.visuals().expectVanillaPack(viewer, first));

        remote.receive(viewer, wire.encode(new InternalWire.Frame(InternalWire.STATE, viewer, token, 2, packState(7, true))));
        sent.clear();
        assertTrue(remote.visuals().expectVanillaPack(viewer, first));
        assertTrue(remote.visuals().expectVanillaPack(viewer, first));
        assertTrue(remote.visuals().expectVanillaPack(viewer, second));
        remote.visuals().finishVanillaPackBatch(viewer);
        remote.visuals().finishVanillaPackBatch(viewer);
        assertEquals(List.of(new Wire.PackExpectation(7, first), new Wire.PackExpectation(7, second),
                new Wire.NativePackBatch(7, List.of(first, second))), sent.stream()
                .filter(frame -> frame.kind() == InternalWire.VERSION).map(frame -> Wire.decode(frame.payload())).toList());

        assertTrue(remote.visuals().expectVanillaPack(viewer, first));
        remote.receive(viewer, wire.encode(new InternalWire.Frame(InternalWire.STATE, viewer, token, 3, packState(8, true))));
        sent.clear();
        remote.visuals().finishVanillaPackBatch(viewer);
        assertTrue(sent.isEmpty());
    }

    private static byte[] packState(long epoch, boolean batches) {
        int flags = batches ? 1 | InternalWire.STATE_NATIVE_PACK_BATCHES : 1;
        return java.nio.ByteBuffer.allocate(12).put((byte) ClientState.ACTIVE.ordinal()).putLong(epoch)
                .put((byte) 0).put((byte) flags).put((byte) 13).array();
    }

    private static List<VisualWire.Operation> visualOperations(List<InternalWire.Frame> frames) {
        var operations = new ArrayList<VisualWire.Operation>();
        for (var frame : frames) {
            if (frame.kind() == InternalWire.VISUAL)
                operations.add(VisualWire.decode(frame.payload()).operation());
            else if (frame.kind() == InternalWire.VISUAL_BATCH)
                for (var member : ((Wire.VisualBatch) Wire.decode(frame.payload())).frames())
                    operations.add(VisualWire.decode(member).operation());
        }
        return operations;
    }
    @Test void protectedNegotiationAndEpochRotation() throws Exception {
        var packets = new ArrayList<Wire.Packet>();
        var player = UUID.randomUUID();
        var bridge = new BridgeServer("net", "backend", ModVersion.DEFAULT_CLIENT_MINIMUM, 128, 40, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID id, byte[] payload) { packets.add(Wire.decode(payload)); }
                    public void warn(UUID id, ClientState state) { }
                }, () -> 1000L, error -> { throw error; });
        bridge.connect(player);
        bridge.receive(player, Wire.encode(new Wire.Hello(Wire.PROTOCOL, ModVersion.clientHelloVersion("3.0.0-dev.30"))));
        long epoch = ((Wire.Welcome) packets.getFirst()).epoch();
        bridge.receive(player, Wire.encode(new Wire.Consent(epoch, true)));
        var manifest = packets.reversed().stream().filter(Wire.Manifest.class::isInstance)
                .map(Wire.Manifest.class::cast).findFirst().orElseThrow();
        bridge.receive(player, Wire.encode(new Wire.Ack(epoch, manifest.revision())));
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, 12)));
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, 13)));
        assertEquals(0, bridge.visuals().version(player));
        var client = new VisualSessionCrypto();
        int cryptoStart = packets.size();
        bridge.receive(player, Wire.encode(new Wire.VisualCryptoOffer(epoch, client.publicKey())));
        var accepted = assertInstanceOf(Wire.VisualCryptoAccept.class, packets.get(cryptoStart));
        var opened = new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.INITIAL_OPEN);
        assertEquals(opened, packets.get(cryptoStart + 1));
        client.establish(accepted.publicKey(), epoch);
        UUID pack = UUID.randomUUID();
        var subscription = bridge.onSession(event -> {
            if (bridge.visuals().version(player) == 13) assertTrue(bridge.visuals().expectVanillaPack(player, pack));
        });
        bridge.receive(player, Wire.encode(new Wire.VisualEncrypted(epoch, client.seal(MeshCacheWire.encode(List.of())))));
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, 13)));
        subscription.close();
        assertEquals(13, bridge.visuals().version(player));
        var identified = new Wire.PackExpectation(epoch, pack);
        var sealed = new Wire.ResourceCatalog(epoch, "", "", Wire.ResourceCatalog.INITIAL_SEALED);
        assertTrue(packets.indexOf(identified) > packets.indexOf(opened));
        assertTrue(packets.indexOf(sealed) > packets.indexOf(identified));
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, dev.expertbridge.api.Visuals.VERSION)));
        assertEquals(dev.expertbridge.api.Visuals.VERSION, bridge.visuals().version(player));
        assertEquals(1, Collections.frequency(packets, sealed));
        int negotiated = packets.size();
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, 16)));
        bridge.receive(player, Wire.encode(new Wire.VisualFeatures(epoch, 13)));
        assertEquals(negotiated, packets.size(), "Fallback offers must not restart the established catalogue");
        packets.clear();
        bridge.tick();
        var encrypted = packets.stream().filter(p -> p instanceof Wire.VisualEncrypted).map(p -> (Wire.VisualEncrypted)p).findFirst().orElseThrow();
        assertInstanceOf(Wire.VisualBatch.class, Wire.decode(client.open(encrypted.bytes())));
        var received = new ArrayList<Wire.ResourceReady>(); bridge.onResourceReady((id, ready) -> received.add(ready));
        var ready = new Wire.ResourceReady(epoch, "example", "a".repeat(64), true);
        bridge.receive(player, Wire.encode(new Wire.VisualEncrypted(epoch, client.seal(Wire.encode(ready)))));
        assertEquals(List.of(ready), received);
        bridge.receive(player, Wire.encode(new Wire.UiFeatures(epoch, dev.expertbridge.api.UiDocument.SCHEMA)));
        var doc = new dev.expertbridge.api.UiDocument(new dev.expertbridge.api.ActionId("demo:screen"),
                dev.expertbridge.api.UiDocument.SCHEMA,
                dev.expertbridge.api.UiDocument.Node.leaf("root", dev.expertbridge.api.UiDocument.Kind.TEXT,
                        new dev.expertbridge.api.UiDocument.Bounds(0, 0, 50, 20), "encrypted UI"));
        bridge.uis().register("demo").open(player, doc);
        packets.clear(); bridge.tick();
        assertTrue(packets.stream().noneMatch(p -> p instanceof Wire.UiChunk));
        boolean uiSeen = false;
        for (var packet : packets) if (packet instanceof Wire.VisualEncrypted secured)
            if (Wire.decode(client.open(secured.bytes())) instanceof Wire.UiChunk) uiSeen = true;
        assertTrue(uiSeen, "UI snapshot must use the encrypted channel");
        bridge.switchBackend(player, "next");
        bridge.receive(player, Wire.encode(new Wire.VisualEncrypted(epoch, client.seal(MeshCacheWire.encode(List.of())))));
        assertEquals(0, bridge.visuals().version(player));
    }

    @Test void internalPayloadEncryptedAndTamperingRejected() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(key, "backend");
        byte[] secret = "private sound and mesh data".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var frame = new InternalWire.Frame(InternalWire.VISUAL, UUID.randomUUID(), UUID.randomUUID(), 1, secret);
        byte[] encoded = wire.encode(frame);
        assertFalse(new String(encoded, java.nio.charset.StandardCharsets.ISO_8859_1).contains("private sound"));
        assertArrayEquals(secret, wire.decode(encoded).payload());
        encoded[encoded.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> wire.decode(encoded));
        assertThrows(IllegalArgumentException.class, () -> new InternalWire(key, "other").decode(wire.encode(frame)));
    }
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void backendResourcesCrossEncryptedInternalLinkAndProxyRelay(boolean wideRelay) {
        UUID player = UUID.randomUUID(), token = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one");
        var sent = new ArrayList<InternalWire.Frame>();
        var remote = new RemoteApi("one", secret, (id, data) -> sent.add(wire.decode(data)), error -> { throw error; });
        remote.join(player);
        UUID challenge = sent.getFirst().token();
        byte[] nonce = java.nio.ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.SYNC, player, token, 0, nonce)));
        int flags = wideRelay ? 1 | InternalWire.STATE_WIDE_RESOURCE_RELAY : 1;
        byte[] state = java.nio.ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(7).put((byte)0).put((byte)flags).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.STATE, player, token, 1, state)));
        int clientVersion = Visuals.WIDE_RESOURCE_CHUNK_VERSION;
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.VERSION, player, token, 2, Wire.encode(new Wire.VisualFeatures(7, clientVersion)))));
        byte[] archive = new byte[54000]; new Random(37).nextBytes(archive);
        assertTrue(remote.visuals().installResourceBundle(player, "example", archive));
        sent.clear();
        for (int tick = 0; tick < 4; tick++) remote.tick();
        var operations = visualOperations(sent);
        var backendChunks = operations.stream().filter(VisualWire.ResourceChunk.class::isInstance)
                .map(VisualWire.ResourceChunk.class::cast).toList();
        int expectedWidth = wideRelay ? VisualWire.ResourceChunk.WIDE_BYTES : VisualWire.ResourceChunk.LEGACY_BYTES;
        assertEquals(Math.ceilDiv(archive.length, expectedWidth), backendChunks.size());
        assertTrue(backendChunks.stream().allMatch(chunk -> chunk.chunkBytes() == expectedWidth));
        var clientPackets = new ArrayList<byte[]>();
        var proxy = new ServerVisuals(id -> true, (id, data) -> clientPackets.add(data), () -> 1000L);
        proxy.negotiate(player, 7, clientVersion);
        var relay = new BackendVisualRelay(proxy);
        for (var op : operations) relay.accept(player, "one", op);
        proxy.tick();
        assertTrue(clientPackets.stream().map(Wire::decode).filter(p -> p instanceof Wire.VisualBatch)
                .map(p -> (Wire.VisualBatch)p).flatMap(p -> p.frames().stream())
                .map(VisualWire::decode).anyMatch(f -> f.operation() instanceof VisualWire.ResourceChunk chunk
                        && chunk.chunkBytes() == VisualWire.ResourceChunk.WIDE_BYTES));
        var bank = new dev.expertbridge.api.Visuals.AudioBank("example", "a".repeat(64), List.of("example:spell"));
        proxy.audioBankReady(player, new Wire.AudioBankReady(7, bank, true));
        clientPackets.clear();
        relay.accept(player, "one", new VisualWire.AudioPlay("example:spell", "minecraft:overworld", dev.expertbridge.api.Visuals.Vec.ZERO, 1, 1));
        proxy.tick();
        assertTrue(clientPackets.stream().map(Wire::decode).filter(p -> p instanceof Wire.VisualBatch)
                .map(p -> (Wire.VisualBatch)p).flatMap(p -> p.frames().stream()).map(VisualWire::decode)
                .anyMatch(f -> f.operation() instanceof VisualWire.AudioPlay));
    }

    @Test void cachedArchiveIsForwardedAsReferenceAfterProxyInventory() {
        UUID player = UUID.randomUUID(), token = UUID.randomUUID();
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        var wire = new InternalWire(secret, "one"); var sent = new ArrayList<InternalWire.Frame>();
        var remote = new RemoteApi("one", secret, (id, data) -> sent.add(wire.decode(data)), error -> { throw error; });
        remote.join(player); UUID challenge = sent.getFirst().token();
        byte[] nonce = java.nio.ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.SYNC, player, token, 0, nonce)));
        byte[] state = java.nio.ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(7).put((byte)0).put((byte)1).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.STATE, player, token, 1, state)));
        byte[] archive = "cached package".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String hash = VisualMeshAssembly.sha256(archive); byte[] hashes = MeshCacheWire.encode(List.of(hash));
        byte[] inventory = java.nio.ByteBuffer.allocate(8 + hashes.length).putLong(7).put(hashes).array();
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.RESOURCE_CACHE, player, token, 2, inventory)));
        remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.VERSION, player, token, 3, Wire.encode(new Wire.VisualFeatures(7, 13)))));
        assertTrue(remote.visuals().installResourceBundle(player, "example", archive)); sent.clear(); remote.tick();
        var ops = visualOperations(sent);
        assertTrue(ops.stream().anyMatch(op -> op instanceof VisualWire.ResourceReference));
        assertFalse(ops.stream().anyMatch(op -> op instanceof VisualWire.ResourceChunk));
        var clientPackets = new ArrayList<byte[]>(); var proxy = new ServerVisuals(id -> true, (id, bytes) -> clientPackets.add(bytes), () -> 1000L);
        proxy.cachedHashes(player, 7, List.of(hash)); proxy.negotiate(player, 7, 13);
        var relay = new BackendVisualRelay(proxy); for (var op : ops) relay.accept(player, "one", op);
        proxy.tick();
        assertTrue(clientPackets.stream().map(Wire::decode).filter(p -> p instanceof Wire.VisualBatch)
                .map(p -> (Wire.VisualBatch)p).flatMap(p -> p.frames().stream()).map(VisualWire::decode)
                .anyMatch(f -> f.operation() instanceof VisualWire.ResourceReference));
        for (int i = 0; i < 5; i++) {
            var busy = new Wire.ResourceBusy(7, "example", hash);
            assertEquals(busy, Wire.decode(Wire.encode(busy)));
            remote.receive(player, wire.encode(new InternalWire.Frame(InternalWire.VERSION, player, token, 4 + i, Wire.encode(busy))));
            assertTrue(remote.visuals().installResourceBundle(player, "example", archive), "Busy must not exhaust retries");
        }
    }
    @Test void relayRegistryAcceptsLargeCatalogueAndRetainsOnlyLiveViewerLeases() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var proxy = new ServerVisuals(id -> true, (id, data) -> {}, () -> 1000L);
        proxy.negotiate(first, 7, 13); proxy.negotiate(second, 8, 13);
        var relay = new BackendVisualRelay(proxy);
        var geometry = new dev.expertbridge.api.VisualMesh.Part("surface", List.of(
                new dev.expertbridge.api.VisualMesh.Vertex(0, 1, 0, .5f, 0),
                new dev.expertbridge.api.VisualMesh.Vertex(-1, -1, 0, 0, 1),
                new dev.expertbridge.api.VisualMesh.Vertex(1, -1, 0, 1, 1)),
                List.of(new dev.expertbridge.api.VisualMesh.Triangle(0, 1, 2)));
        dev.expertbridge.api.VisualMesh.Asset shared = null;
        for (int i = 0; i < 320; i++) {
            var mesh = new dev.expertbridge.api.VisualMesh.Asset(new dev.expertbridge.api.ActionId("example:mesh" + i),
                    List.of(geometry), new dev.expertbridge.api.VisualMesh.Png(1, 1, VisualMeshCodecTest.png()));
            if (i == 0) shared = mesh;
            for (var chunk : VisualMeshAssembly.chunks(mesh)) relay.accept(first, "one", chunk);
            var asset = new dev.expertbridge.api.Visuals.Asset(new dev.expertbridge.api.ActionId("example:asset" + i), List.of(
                    new dev.expertbridge.api.Visuals.Part("body", "", dev.expertbridge.api.Visuals.Bone.INHERIT,
                            dev.expertbridge.api.Visuals.Kind.MODEL, dev.expertbridge.api.Visuals.Transform.IDENTITY,
                            List.of(new dev.expertbridge.api.Visuals.Model(mesh.id().value(), 1, dev.expertbridge.api.Visuals.Vec.ZERO, "surface")),
                            1, dev.expertbridge.api.Visuals.View.ALWAYS, 0, 0)));
            relay.accept(first, "one", new VisualWire.Define(asset));
        }
        for (var chunk : VisualMeshAssembly.chunks(shared)) relay.accept(second, "two", chunk);
        var scoped = new dev.expertbridge.api.VisualMesh.Asset(VisualMeshAssembly.scopedMesh(shared), shared.parts(), shared.texture());
        relay.clear(first);
        assertThrows(IllegalArgumentException.class, () -> proxy.registerMesh(scoped), "Second viewer still owns this mesh");
        relay.clear(second);
        assertTrue(proxy.registerMesh(scoped), "Last viewer releases the mesh");
        assertEquals(0, proxy.diagnostics().get("assets"));
    }
    @Test void simultaneousViewersShareOneBoundedResourceAssembly() {
        var packets = new HashMap<UUID, List<byte[]>>();
        var proxy = new ServerVisuals(id -> true, (id, bytes) -> packets.computeIfAbsent(id, ignored -> new ArrayList<>()).add(bytes), () -> 1000L);
        var relay = new BackendVisualRelay(proxy); var viewers = new ArrayList<UUID>();
        byte[] archive = new byte[20000]; new Random(32).nextBytes(archive);
        String hash = VisualMeshAssembly.sha256(archive);
        var first = new VisualWire.ResourceChunk("example", hash, 0, 2, archive.length, Arrays.copyOfRange(archive, 0, 16384));
        var last = new VisualWire.ResourceChunk("example", hash, 1, 2, archive.length, Arrays.copyOfRange(archive, 16384, archive.length));
        for (int i = 0; i < 20; i++) {
            UUID viewer = UUID.randomUUID(); viewers.add(viewer); proxy.negotiate(viewer, i + 1, 13);
            relay.accept(viewer, "one", first);
        }
        assertEquals(archive.length, relay.pendingResourceBytes(), "Concurrent viewers must share one allocation");
        relay.accept(viewers.getFirst(), "one", new VisualWire.Clear());
        assertEquals(archive.length, relay.pendingResourceBytes(), "Scene snapshot must preserve the unrelated resource stream");
        for (UUID viewer : viewers) relay.accept(viewer, "one", last);
        assertEquals(0, relay.pendingResourceBytes(), "Completed stream must release its assembly");
        proxy.tick();
        for (UUID viewer : viewers)
            assertTrue(packets.get(viewer).stream().map(Wire::decode).filter(p -> p instanceof Wire.VisualBatch)
                    .map(p -> (Wire.VisualBatch)p).flatMap(p -> p.frames().stream()).map(VisualWire::decode)
                    .anyMatch(f -> f.operation() instanceof VisualWire.ResourceChunk));
        UUID late = UUID.randomUUID(); proxy.negotiate(late, 30, 13);
        relay.accept(late, "one", first); assertEquals(archive.length, relay.pendingResourceBytes());
        relay.disconnect(late); assertEquals(0, relay.pendingResourceBytes(), "Disconnect must release unfinished data");
    }

    @Test void relaySharesAnArchiveAcrossChunkWidthsAndIsolatesAMismatchedViewer() {
        var packets = new HashMap<UUID, List<byte[]>>();
        var proxy = new ServerVisuals(id -> true,
                (id, bytes) -> packets.computeIfAbsent(id, ignored -> new ArrayList<>()).add(bytes), () -> 1000L);
        var relay = new BackendVisualRelay(proxy);
        UUID modern = UUID.randomUUID(), legacy = UUID.randomUUID(), corrupt = UUID.randomUUID();
        int wide = VisualWire.ResourceChunk.WIDE_BYTES, narrow = VisualWire.ResourceChunk.LEGACY_BYTES;
        proxy.negotiate(modern, 7, Visuals.WIDE_RESOURCE_CHUNK_VERSION);
        proxy.negotiate(legacy, 8, 13);
        proxy.negotiate(corrupt, 9, 13);
        byte[] archive = new byte[53_000];
        new Random(49).nextBytes(archive);
        String hash = VisualMeshAssembly.sha256(archive);
        relay.accept(modern, "one", VisualWire.ResourceChunk.slice("example", hash, 0, wide, archive));
        relay.accept(legacy, "one", VisualWire.ResourceChunk.slice("example", hash, 0, narrow, archive));
        byte[] corrupted = archive.clone();
        corrupted[0] ^= 1;
        assertThrows(IllegalArgumentException.class,
                () -> relay.accept(corrupt, "one", VisualWire.ResourceChunk.slice("example", hash, 0, narrow, corrupted)));
        assertEquals(archive.length, relay.pendingResourceBytes());
        relay.accept(legacy, "one", VisualWire.ResourceChunk.slice("example", hash, 1, narrow, archive));
        relay.accept(modern, "one", VisualWire.ResourceChunk.slice("example", hash, 1, wide, archive));
        relay.accept(legacy, "one", VisualWire.ResourceChunk.slice("example", hash, 2, narrow, archive));
        relay.accept(legacy, "one", VisualWire.ResourceChunk.slice("example", hash, 3, narrow, archive));
        assertEquals(0, relay.pendingResourceBytes());
        for (int tick = 0; tick < 4; tick++) proxy.tick();
        assertTrue(ResourceBundleTest.drain(packets.get(corrupt)).stream().noneMatch(VisualWire.ResourceChunk.class::isInstance));
        for (UUID viewer : List.of(modern, legacy)) {
            byte[] delivered = new byte[archive.length];
            for (var operation : ResourceBundleTest.drain(packets.get(viewer))) {
                if (operation instanceof VisualWire.ResourceChunk chunk) {
                    assertEquals(viewer.equals(modern) ? wide : narrow, chunk.chunkBytes());
                    chunk.copyToArchive(delivered);
                }
            }
            assertArrayEquals(archive, delivered);
        }
    }
}

