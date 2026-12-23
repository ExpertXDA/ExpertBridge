package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.util.*;
import java.util.function.*;

/** Server-owned declarative state. Writes coalesce until tick; snapshots are bandwidth limited. */
public final class ServerVisuals implements Visuals {
    public interface Transport {
        void send(UUID viewer, byte[] bytes);
    }

    private static final int BYTES_PER_SECOND = 262_144;
    private static final int DIRECT_PREPARATION_PRIORITY_BYTES = 64 * 1024;
    private static final int WIDE_RESOURCE_BYTES_PER_SECOND = 512 * 1024;
    private static final int WIDE_RESOURCE_WINDOW = 2;
    private static final long RESOURCE_ACK_IDLE_MILLIS = 60_000;
    private static final int CUE_BYTE_RESERVE = 12_288;
    private static final int MAX_PENDING_AUDIO = 64;
    private static final long AUDIO_LIFETIME_MILLIS = 500;
    private static final int REGISTRY_ASSETS = 1024;
    private static final long REGISTRY_BYTES = 64L * 1024 * 1024;
    private final Map<ActionId, String> definitionDigests = new HashMap<>();

    private record SharedBundle(String hash, byte[] bytes, PreparedResourceBundle prepared) {}
    private record ResourceProgress(long sent, long total) {}
    private record ResourceRetry(String hash, long at) {}
    private static final class ResourceDemand {
        final String hash;
        final Set<Object> profiles = new HashSet<>();
        boolean direct;

        ResourceDemand(String hash) { this.hash = hash; }
    }
    private static final class ResourceTransfer {
        final String namespace;
        final SharedBundle bundle;
        final int chunkBytes;
        final int count;
        int next, queued;
        final ArrayDeque<ResourceChunkPreparation.Ticket> preparations = new ArrayDeque<>();

        ResourceTransfer(String namespace, SharedBundle bundle, int chunkBytes) {
            this.namespace = namespace;
            this.bundle = bundle;
            this.chunkBytes = chunkBytes;
            this.count = Math.ceilDiv(bundle.bytes().length, chunkBytes);
        }
    }
    private static final class Viewer {
        long epoch, sequence, window, lastSent, prepareSequence, sceneRevision;
        final Map<ActionId, VisualWire.Prepare> preparations = new LinkedHashMap<>();
        final Set<ActionId> explicitPreparations = new HashSet<>();
        final Map<ActionId, Integer> profilePins = new HashMap<>();
        final Set<ActionId> ready = new HashSet<>();
        int bytes, wideResourceBytes, version = 1;
        boolean snapshot, relayedResources, backendWideResources;
        final Map<UUID, HeldMask> masks = new LinkedHashMap<>();
        final Map<UUID, HeldPose> poses = new LinkedHashMap<>();
        final Map<UUID, Presentation> presentations = new LinkedHashMap<>();
        final Map<UUID, Map<String, Material>> materials = new LinkedHashMap<>();
        final Map<UUID, Map<String, Tint>> tints = new LinkedHashMap<>();
        final Set<ActionId> knownMeshes = new HashSet<>();
        // The wire keeps definitions immutable until Clear. Release instances immediately, but
        // remember the obsolete resident slots until this viewer reuses an ID or needs space.
        final Set<ActionId> retiredAssets = new HashSet<>();
        final Map<ActionId, Integer> retiredMeshes = new HashMap<>();
        final Set<String> cachedHashes = new HashSet<>();
        final Set<String> cachedBundleHashes = new HashSet<>();
        final Map<String, String> resourceBundles = new HashMap<>();
        final Map<String, ResourceDemand> resourceDemands = new HashMap<>();
        final Map<String, String> readyResourceBundles = new HashMap<>();
        final Map<String, Wire.ResourceCatalog> readyCatalogs = new HashMap<>();
        final LinkedHashMap<String, Integer> resourceAttempts = new LinkedHashMap<>();
        final Map<String, ResourceTransfer> resourceTransfers = new LinkedHashMap<>();
        final Map<String, ResourceRetry> resourceRetries = new HashMap<>();
        final Map<String, Long> resourceDeadlines = new HashMap<>();
        final LinkedHashMap<String, ResourceProgress> resourceProgress = new LinkedHashMap<>();
        final Map<String, ResourceFailure> resourceFailures = new HashMap<>();
        final Set<String> resourceBusy = new HashSet<>();
        final Map<String,String> resourceLastHash = new HashMap<>();
        final Set<ActionId> requestedMeshes = new HashSet<>();
        final Set<ActionId> knownAssets = new LinkedHashSet<>();
        final Map<String, AudioBank> audioBanks = new LinkedHashMap<>();
        final Map<UUID, Instance> instances = new LinkedHashMap<>(),
                sentInstances = new HashMap<>();
        final Map<UUID, Integer> instanceParts = new HashMap<>();
        int drawableParts;
        final Map<UUID, Set<UUID>> children = new HashMap<>();
        final Map<UUID, Long> generations = new HashMap<>();
        final Map<UUID, Long> leaseDeadlines = new LinkedHashMap<>();
        final Map<UUID, Integer> pendingLeases = new LinkedHashMap<>();
        final Map<UUID,Object> pendingLeaseStamps=new HashMap<>();
        final ArrayDeque<Object> protectedAttempts = new ArrayDeque<>();
        final Map<UUID, Map<String, VisualWire.Operation>> animations = new LinkedHashMap<>();
        final Map<TimedTrack, Integer> timedTrackTemplates = new HashMap<>();
        final LinkedHashMap<String, VisualWire.Operation> pending = new LinkedHashMap<>();
        final Map<String, Long> audioDeadlines = new HashMap<>();
        final IdentityHashMap<VisualWire.Operation,ResourceChunkPreparation.Prepared> preparedResourceFrames=new IdentityHashMap<>();
        final IdentityHashMap<VisualWire.Operation,ResourceChunkPreparation.Ticket> preparedResourceTickets=new IdentityHashMap<>();
        final LinkedHashMap<UUID, VisualWire.CueEvent> cues = new LinkedHashMap<>();
        final LinkedHashSet<UUID> recentCues = new LinkedHashSet<>();
    }

    private record TimedTrack(String node, List<Keyframe> frames, boolean loop) {
        TimedTrack(Animation animation) {
            this(animation.node(), animation.frames(), animation.loop());
        }
    }

    // Legacy keys+snapshots and shared snapshots+copies each have a 32 MiB payload budget.
    // Existing active transfers retain their own bundles independently of these bounded lookup caches.
    // The identity key is never trusted without comparing the snapshot, so mutations invalidate it.
    private final LinkedHashMap<byte[], PreparedResourceBundle> preparedBundles = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<String, SharedBundle> bundles = new LinkedHashMap<>(16, .75f, true);
    private final Map<ActionId, Asset> assets = new LinkedHashMap<>();
    private final Map<String, Set<ActionId>> modelConsumers = new HashMap<>();
    private final Map<ActionId, Set<ActionId>> referenceCache = new HashMap<>();
    private final Map<ActionId, List<VisualWire.MeshChunk>> meshes = new LinkedHashMap<>();
    private final Map<ActionId, Integer> meshSizes = new HashMap<>();
    private java.util.function.BiConsumer<UUID, Wire.ResourceCatalog> resourcePlan = (viewer, plan) -> {};
    private java.util.function.BiPredicate<UUID, Wire.PackExpectation> packPlan = (viewer, plan) -> false;
    private Consumer<UUID> packBatchEnd = viewer -> {};
    private Predicate<UUID> allowBundleBulk = viewer -> true;
    void backendWideResources(UUID viewer, long epoch, boolean supported) {
        thread();
        var state = viewers.get(viewer);
        if (state != null && state.epoch == epoch) state.backendWideResources = supported;
    }

    void resourcePlan(java.util.function.BiConsumer<UUID, Wire.ResourceCatalog> consumer) {
        resourcePlan = Objects.requireNonNull(consumer);
    }
    void bundleBulkGate(Predicate<UUID> admission) {
        allowBundleBulk = Objects.requireNonNull(admission);
    }

    void vanillaPackPlan(java.util.function.BiPredicate<UUID, Wire.PackExpectation> consumer) {
        packPlan = Objects.requireNonNull(consumer);
    }

    void vanillaPackBatchEnd(Consumer<UUID> consumer) {
        packBatchEnd = Objects.requireNonNull(consumer);
    }

    @Override public void finishVanillaPackBatch(UUID viewer) {
        thread();
        packBatchEnd.accept(viewer);
    }

    @Override public boolean expectVanillaPack(UUID viewer, UUID pack) {
        thread();
        var state = viewers.get(viewer);
        return state != null && state.version >= 13 && packPlan.test(viewer, new Wire.PackExpectation(state.epoch, pack));
    }
    private int meshBytes;
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final Predicate<UUID> active;
    private final Transport transport;
    private final ResourceChunkPreparation resourcePreparation;
    private final LongSupplier clock;
    private final Thread owner = Thread.currentThread();
    private long sentBytes, sentFrames, rejected, snapshots;

    public ServerVisuals(Predicate<UUID> active, Transport transport, LongSupplier clock) {
        this(active,transport,clock,null);
    }

    ServerVisuals(Predicate<UUID> active, Transport transport, LongSupplier clock, ResourceChunkPreparation resourcePreparation) {
        this.resourcePreparation=resourcePreparation;
        this.active = active;
        this.transport = transport;
        this.clock = clock;
    }

    private void thread() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("Visual API must run on the owning platform thread");
    }

    public void negotiate(UUID id, long epoch) {
        thread();
        if (!active.test(id)) return;
        var viewer = viewers.get(id);
        if (viewer == null || viewer.epoch != epoch) {
            viewer = new Viewer();
            viewer.epoch = epoch;
            viewers.put(id, viewer);
        }
        snapshot(id);
    }

    public void negotiate(UUID id, long epoch, int version) {
        thread();
        if (!active.test(id)) return;
        var v = viewers.get(id);
        boolean fresh = v == null || v.epoch != epoch;
        if (fresh) {
            v = new Viewer();
            v.epoch = epoch;
            viewers.put(id, v);
        }
        int selected = Math.max(v.version, Math.min(Visuals.VERSION, version));
        if (fresh || selected != v.version) {
            v.version = selected;
            snapshot(id);
        }
    }

    public void cachedHashes(UUID id, long epoch, Collection<String> hashes) {
        thread();
        if (!active.test(id)) return;
        var v = viewers.get(id);
        if (v == null || v.epoch != epoch) { v = new Viewer(); v.epoch = epoch; viewers.put(id, v); }
        if (hashes.size() > 900 || hashes.stream().anyMatch(h -> h == null || !h.matches("[0-9a-f]{64}")))
            throw new IllegalArgumentException("Invalid cache inventory");
        v.cachedHashes.clear(); v.cachedHashes.addAll(hashes);
        v.cachedBundleHashes.clear(); v.cachedBundleHashes.addAll(hashes);
        if (hashes.isEmpty()) resetResourceInventory(id,v);
    }

    /** Backend proxy path: hashes may refer to whole archives, never scoped proxy meshes. */
    public void cachedBundleHashes(UUID id, long epoch, Collection<String> hashes) {
        thread();
        var v = viewers.get(id);
        if (v == null || v.epoch != epoch) { v = new Viewer(); v.epoch = epoch; viewers.put(id, v); }
        if (hashes.size() > 900 || hashes.stream().anyMatch(h -> h == null || !h.matches("[0-9a-f]{64}")))
            throw new IllegalArgumentException("Invalid cache inventory");
        v.cachedBundleHashes.clear(); v.cachedBundleHashes.addAll(hashes);
        if (hashes.isEmpty()) resetResourceInventory(id,v);
    }

    /** Cache inventory invalidation is not cancellation of an in-flight one-shot install. */
    private void resetResourceInventory(UUID id,Viewer v) {
        for(var ready:List.copyOf(v.readyResourceBundles.entrySet())) {
            String ns=ready.getKey(),hash=ready.getValue();
            v.readyResourceBundles.remove(ns);
            if(!hash.equals(v.resourceBundles.get(ns)))continue;
            v.resourceBundles.remove(ns);v.resourceDeadlines.remove(ns);
            if(v.relayedResources) {v.resourceBusy.add(ns);continue;}
            var bundle=bundles.get(hash);
            if(bundle!=null)installBundle(id,ns,bundle.prepared());
            else {rememberResource(v,ns,v.resourceProgress.getOrDefault(ns,new ResourceProgress(0,-1)));v.resourceFailures.put(ns,ResourceFailure.ARCHIVE_UNAVAILABLE);}
        }
        // Non-ready transfers and pending reload ACKs retain their advertised exact hash/deadline.
    }

    /** Mark resources as backend-owned so only the backend schedules retries. */
    public void relayedResources(UUID viewer) {
        thread(); var v = viewers.get(viewer); if (v != null) v.relayedResources = true;
    }

    /** A negative acknowledgement invalidates the advertised hash, allowing a bounded retry. */
    public void resourceReady(UUID id, Wire.ResourceReady ack) {
        resourceReady(id, ack.epoch(), ack.namespace(), ack.hash(), ack.ready());
    }

    public void resourceReady(UUID id, long epoch, String namespace, String hash, boolean ready) {
        thread(); var v = viewers.get(id);
        if (v == null || v.epoch != epoch || !Objects.equals(v.resourceBundles.get(namespace), hash)) return;
        if (ready) { v.resourceBusy.remove(namespace); v.resourceFailures.remove(namespace); v.resourceDeadlines.remove(namespace); v.readyResourceBundles.put(namespace, hash); v.resourceAttempts.remove(namespace + "/" + hash); return; }
        if (!ready) {
            rememberResource(v,namespace,v.resourceProgress.getOrDefault(namespace,new ResourceProgress(0,-1)));
            v.resourceFailures.put(namespace,ResourceFailure.CLIENT_REJECTED);
            v.resourceDeadlines.remove(namespace);
            v.resourceBundles.remove(namespace); v.readyResourceBundles.remove(namespace); v.cachedHashes.remove(hash); v.cachedBundleHashes.remove(hash);
            discardResourceTransfer(v, namespace);
            v.pending.keySet().removeIf(key -> key.startsWith("resource/" + namespace + "/"));
            // Backoff belongs to the viewer attempt, not to the evictable archive cache.
            if (!v.relayedResources && v.resourceAttempts.getOrDefault(namespace + "/" + hash, 0) < 3)
                v.resourceRetries.put(namespace, new ResourceRetry(hash, clock.getAsLong() + 5_000));
            else {
                var demand = v.resourceDemands.get(namespace);
                if (demand != null && demand.hash.equals(hash) && demand.profiles.isEmpty())
                    v.resourceDemands.remove(namespace);
            }
        }
    }

    /** A busy trusted relay did not attempt delivery; defer the next caller-driven offer. */
    public void resourceBusy(UUID id, long epoch, String namespace, String hash) {
        thread(); var v=viewers.get(id);
        if (v == null || v.epoch != epoch || !Objects.equals(v.resourceBundles.get(namespace), hash)) return;
        v.resourceBusy.add(namespace); v.resourceFailures.remove(namespace); v.resourceDeadlines.remove(namespace); v.resourceBundles.remove(namespace); v.readyResourceBundles.remove(namespace); discardResourceTransfer(v, namespace); v.resourceRetries.remove(namespace);
        v.pending.keySet().removeIf(key -> key.startsWith("resource/" + namespace + "/"));
        String key=namespace + "/" + hash; int attempts=v.resourceAttempts.getOrDefault(key,0);
        if (attempts <= 1) v.resourceAttempts.remove(key); else v.resourceAttempts.put(key,attempts-1);
    }

    /** Forward a cache reference from a trusted backend without materializing the archive on the proxy. */
    public boolean resourceReference(UUID viewer, String namespace, String hash) {
        thread(); var v=viewers.get(viewer);
        if (v == null || v.version < 13 || !v.cachedBundleHashes.contains(hash)) return false;
        var reference = new VisualWire.ResourceReference(namespace, hash);
        beginResource(v,namespace,hash,new ResourceProgress(0,-1));
        v.resourceDeadlines.remove(namespace); v.resourceBundles.put(namespace, hash); v.readyResourceBundles.remove(namespace);
        v.pending.put("resource/" + namespace + "/ref", reference);
        return true;
    }

    @Override
    public boolean resourceReady(UUID viewer, String namespace, String archiveSha256) {
        thread();
        if (namespace == null || archiveSha256 == null) return false;
        var v = viewers.get(viewer);
        return active.test(viewer) && v != null && v.version >= 13
                && archiveSha256.equals(v.resourceBundles.get(namespace))
                && archiveSha256.equals(v.readyResourceBundles.get(namespace));
    }

    @Override public boolean catalogReady(UUID viewer, String namespace, String archiveSha256) {
        thread();
        if (!resourceReady(viewer, namespace, archiveSha256)) return false;
        var catalog = viewers.get(viewer).readyCatalogs.get(namespace);
        return catalog != null && catalog.status() == 1 && archiveSha256.equals(catalog.hash());
    }

    ResourceProfiles.ItemState profileBundleState(UUID viewer, String namespace, String digest) {
        thread();
        var state = viewers.get(viewer);
        if (state == null) return ResourceProfiles.ItemState.WAITING;
        if (catalogReady(viewer, namespace, digest)) return ResourceProfiles.ItemState.READY;
        var report = state.readyCatalogs.get(namespace);
        if (report != null && report.status() == 2 && digest.equals(report.hash()))
            return ResourceProfiles.ItemState.REJECTED;
        int attempts = state.resourceAttempts.getOrDefault(namespace + "/" + digest, 0);
        return attempts >= 3 && !digest.equals(state.resourceBundles.get(namespace))
                ? ResourceProfiles.ItemState.REJECTED : ResourceProfiles.ItemState.WAITING;
    }

    long profileBundleProgress(UUID viewer, String namespace, String digest) {
        thread();
        var state = viewers.get(viewer);
        if (state == null || !digest.equals(state.resourceLastHash.get(namespace))) return 0;
        var progress = state.resourceProgress.get(namespace);
        return progress == null ? 0 : progress.sent();
    }

    ResourceProfiles.ItemState profileAudioState(UUID viewer, String namespace, String digest) {
        thread();
        var state = viewers.get(viewer);
        var bank = state == null ? null : state.audioBanks.get(namespace);
        if (bank == null) return ResourceProfiles.ItemState.WAITING;
        return digest.equals(bank.hash()) ? ResourceProfiles.ItemState.READY : ResourceProfiles.ItemState.REJECTED;
    }

    void catalogReady(UUID viewer, Wire.ResourceCatalog report) {
        thread();
        var state = viewers.get(viewer);
        if (state == null || state.epoch != report.epoch() || (report.status() != 1 && report.status() != 2)
                || !resourceReady(viewer, report.namespace(), report.hash())) return;
        state.readyCatalogs.put(report.namespace(), report);
    }

    @Override public Map<String, CatalogStage> catalogStatus(UUID viewer) {
        thread();
        var state = viewers.get(viewer);
        if (state == null) return Map.of();
        var result = new LinkedHashMap<String, CatalogStage>();
        state.resourceBundles.forEach((namespace, hash) -> {
            var report = state.readyCatalogs.get(namespace);
            CatalogStage stage = report != null && report.hash().equals(hash)
                    ? report.status() == 1 ? CatalogStage.RESIDENT : CatalogStage.REJECTED : CatalogStage.PREPARING;
            result.put(namespace, stage);
        });
        return Map.copyOf(result);
    }


    @Override
    public List<PreparedMeshAsset> prepareMeshCatalog(String namespace, PreparedResourceBundle bundle) {
        return VisualCatalogArchive.read(namespace, bundle);
    }

    @Override
    public boolean installResourceBundle(UUID viewer, String namespace, byte[] archive) {
        thread();
        var v = viewers.get(viewer);
        if (v == null || v.version < 13 || archive == null || archive.length < 1 || archive.length > 8 * 1024 * 1024
                || namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) return false;
        var prepared = preparedBundles.get(archive);
        if (prepared == null || !prepared.matches(archive)) {
            prepared = prepareResourceBundle(archive);
            preparedBundles.put(archive, prepared);
            while (preparedBundles.size() > 8 || preparedBundles.values().stream().mapToLong(b -> 2L * b.size()).sum() > 32L * 1024 * 1024)
                preparedBundles.remove(preparedBundles.keySet().iterator().next());
        }
        return installPreparedResourceBundle(viewer, namespace, prepared);
    }

    @Override
    public boolean installPreparedResourceBundle(UUID viewer, String namespace, PreparedResourceBundle prepared) {
        thread();
        if (!installBundle(viewer, namespace, prepared)) return false;
        resourceDemand(viewers.get(viewer), namespace, prepared.hash()).direct = true;
        return true;
    }

    void claimProfileBundle(UUID viewer, long epoch, String namespace, PreparedResourceBundle prepared, Object profile) {
        thread();
        var v = viewers.get(viewer);
        if (v == null || v.epoch != epoch) return;
        if (installBundle(viewer, namespace, prepared))
            resourceDemand(v, namespace, prepared.hash()).profiles.add(profile);
    }

    void claimExistingProfileBundle(UUID viewer, long epoch, String namespace, String hash, Object profile) {
        thread();
        var v = viewers.get(viewer);
        if (v == null || v.epoch != epoch) return;
        var demand = v.resourceDemands.get(namespace);
        if (demand != null && demand.hash.equals(hash)) demand.profiles.add(profile);
    }

    private static ResourceDemand resourceDemand(Viewer v, String namespace, String hash) {
        var demand = v.resourceDemands.get(namespace);
        if (demand != null && demand.hash.equals(hash)) return demand;
        demand = new ResourceDemand(hash);
        v.resourceDemands.put(namespace, demand);
        return demand;
    }

    void releaseProfileBundle(UUID viewer, long epoch, String namespace, String hash, Object profile) {
        thread();
        var v = viewers.get(viewer);
        if (v == null || v.epoch != epoch) return;
        var demand = v.resourceDemands.get(namespace);
        if (demand == null || !demand.hash.equals(hash) || !demand.profiles.remove(profile)
                || demand.direct || !demand.profiles.isEmpty()) return;
        v.resourceDemands.remove(namespace);
        v.resourceBundles.remove(namespace, hash);
        v.readyResourceBundles.remove(namespace, hash);
        v.readyCatalogs.remove(namespace);
        v.resourceRetries.remove(namespace);
        v.resourceDeadlines.remove(namespace);
        v.resourceFailures.remove(namespace);
        v.resourceBusy.remove(namespace);
        v.resourceProgress.remove(namespace);
        v.resourceLastHash.remove(namespace);
        v.resourceAttempts.remove(namespace + "/" + hash);
        v.audioBanks.remove(namespace);
        discardResourceTransfer(v, namespace);
        v.pending.keySet().removeIf(key -> key.startsWith("resource/" + namespace + "/"));
        if (v.version >= Visuals.RESOURCE_RELEASE_VERSION)
            v.pending.put("resource-release/" + namespace + "/" + hash, new VisualWire.ResourceRelease(namespace, hash));
    }

    private boolean installBundle(UUID viewer, String namespace, PreparedResourceBundle prepared) {
        var v = viewers.get(viewer);
        if (v == null || v.version < 13 || prepared == null
                || namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}")) return false;
        if (v.version < Visuals.PCM_RESOURCE_VERSION && prepared.requiresPcmResources()) return false;
        if (v.version < Visuals.GUI_RESOURCE_VERSION && prepared.requiresGuiResources()) return false;
        String hash = prepared.hash();
        var bundle = bundles.get(hash);
        if (bundle != null && bundle.prepared() != prepared && !prepared.matches(bundle.bytes())) throw new IllegalArgumentException("Bundle digest collision");
        if (hash.equals(v.resourceBundles.get(namespace))) return true;
        var retry = v.resourceRetries.get(namespace);
        if (retry != null && retry.hash().equals(hash) && clock.getAsLong() < retry.at()) return true;
        v.resourceRetries.remove(namespace);
        if (!v.resourceBundles.containsKey(namespace) && v.resourceBundles.size() >= 8) return false;
        String attemptKey = namespace + "/" + hash;
        if (v.resourceAttempts.getOrDefault(attemptKey, 0) >= 3) return false;
        if (bundle == null) {
            bundle = new SharedBundle(hash, prepared.copyArchive(), prepared);
            bundles.put(hash, bundle);
            while (bundles.size() > 8 || bundles.values().stream().mapToLong(b -> 2L * b.bytes().length).sum() > 32L * 1024 * 1024)
                bundles.remove(bundles.keySet().iterator().next());
        }
        v.resourceAttempts.put(attemptKey, v.resourceAttempts.getOrDefault(attemptKey, 0) + 1);
        if (v.resourceAttempts.size() > 64) v.resourceAttempts.remove(v.resourceAttempts.keySet().iterator().next());
        v.pending.keySet().removeIf(key -> key.startsWith("resource/" + namespace + "/"));
        v.audioBanks.remove(namespace);
        v.readyCatalogs.remove(namespace);
        beginResource(v,namespace,hash,new ResourceProgress(0,prepared.size()));
        v.resourceDeadlines.remove(namespace); v.resourceBundles.put(namespace, hash); v.readyResourceBundles.remove(namespace);
        discardResourceTransfer(v, namespace);
        if (prepared.requiresGuiResources()) resourcePlan.accept(viewer, new Wire.ResourceCatalog(v.epoch, namespace, hash, 3));
        if (v.cachedBundleHashes.contains(hash)) {
            v.pending.put("resource/" + namespace + "/ref", new VisualWire.ResourceReference(namespace, hash));
        } else {
            boolean wideTransport = v.relayedResources || v.backendWideResources
                    || resourcePreparation != null && protectedDispatch != null;
            int chunkBytes = v.version >= WIDE_RESOURCE_CHUNK_VERSION && wideTransport
                    ? VisualWire.ResourceChunk.WIDE_BYTES : VisualWire.ResourceChunk.LEGACY_BYTES;
            v.resourceTransfers.put(namespace, new ResourceTransfer(namespace, bundle, chunkBytes));
        }
        return true;
    }

    @Override
    public boolean playAudio(UUID viewer, String event, String dimension, Vec origin, float volume, float pitch) {
        thread();
        var v = viewers.get(viewer);
        if (v == null || v.version < 13) return false;
        String namespace = event.substring(0, Math.max(0, event.indexOf(':')));
        var bank = v.audioBanks.get(namespace);
        if (bank == null || !bank.events().contains(event) || v.audioDeadlines.size() >= MAX_PENDING_AUDIO) return false;
        String key = "audio/" + UUID.randomUUID();
        v.pending.put(key, new VisualWire.AudioPlay(event, dimension, origin, volume, pitch));
        v.audioDeadlines.put(key, clock.getAsLong() + AUDIO_LIFETIME_MILLIS);
        return true;
    }

    @Override
    public boolean presentation(UUID id, Presentation presentation) {
        thread();
        if (version(id) < 7) return false;
        var v = viewers.get(id);
        var instance = v.instances.get(presentation.instance());
        if (instance == null || instance.attachment().target() != Target.ENTITY) return false;
        if (!presentation.equals(v.presentations.put(presentation.instance(), presentation)))
            v.pending.put("presentation/" + presentation.instance(), new VisualWire.Present(presentation));
        return true;
    }

    @Override
    public boolean tint(UUID viewer, Tint tint) {
        thread();
        if (version(viewer) < 9) return false;
        var v = viewers.get(viewer);
        var instance = v.instances.get(tint.instance());
        if (instance == null || assets.get(instance.asset()).parts().stream()
                .noneMatch(part -> part.key().equals(tint.node()) && part.kind() == Kind.MODEL
                        && part.models().stream().allMatch(model -> model.item().length() <= 128
                        && meshes.containsKey(new ActionId(model.item()))))) return false;
        var nodes = v.tints.computeIfAbsent(instance.id(), ignored -> new LinkedHashMap<>());
        if (!tint.equals(nodes.put(tint.node(), tint)))
            v.pending.put("tint/" + instance.id() + "/" + tint.node(), new VisualWire.TintState(tint));
        return true;
    }

    @Override
    public boolean material(UUID viewer, Material material) {
        thread();
        if (version(viewer) < 8) return false;
        var v = viewers.get(viewer);
        var instance = v.instances.get(material.instance());
        if (instance == null || assets.get(instance.asset()).parts().stream()
                .noneMatch(part -> part.key().equals(material.node()) && part.kind() == Kind.MODEL
                        && part.models().stream().allMatch(model -> model.item().length() <= 128
                        && meshes.containsKey(new ActionId(model.item()))))) return false;
        var nodes = v.materials.computeIfAbsent(instance.id(), ignored -> new LinkedHashMap<>());
        if (!material.equals(nodes.put(material.node(), material)))
            v.pending.put("material/" + instance.id() + "/" + material.node(), new VisualWire.MaterialState(material));
        return true;
    }

    @Override
    public boolean prepare(UUID id, ActionId assetId) {
        thread();
        if (!queuePreparation(id, assetId)) return false;
        viewers.get(id).explicitPreparations.add(assetId);
        return true;
    }

    private boolean queuePreparation(UUID id, ActionId assetId) {
        if (version(id) < 7) return false;
        var asset = assets.get(assetId);
        if (asset == null) throw new IllegalArgumentException("Unregistered visual asset");
        if (version(id) < 9 && VisualWire.bodyRoots(asset)) return false;
        var v = viewers.get(id);
        if (v.preparations.containsKey(assetId)) return true;
        if (!admitResources(id, v, asset)) { rejected++; return false; }
        queueMeshes(v, asset);
        if (!v.knownAssets.contains(assetId))
            v.pending.put("asset/" + assetId, new VisualWire.Define(asset));
        var prepare = new VisualWire.Prepare(assetId, resourceHash(asset), ++v.prepareSequence);
        v.preparations.put(assetId, prepare);
        v.pending.put("prepare/" + assetId, prepare);
        return true;
    }

    private String resourceHash(Asset asset) {
        return definitionDigests.computeIfAbsent(asset.id(), ignored -> VisualResourceHash.hash(asset, id -> {
            var chunks = meshes.get(id);
            return chunks == null ? null : chunks.getFirst().sha256();
        }));
    }

    @Override public Optional<String> definitionDigest(ActionId assetId) {
        thread();
        return Optional.ofNullable(assets.get(assetId)).map(this::resourceHash);
    }

    @Override public Optional<Asset> definition(ActionId assetId) {
        thread();
        return Optional.ofNullable(assets.get(assetId));
    }

    ResourceProfiles.ItemState profileAssetState(UUID viewer, ActionId asset, String hash) {
        thread();
        var state = viewers.get(viewer);
        var definition = assets.get(asset);
        if (definition == null || state == null) return ResourceProfiles.ItemState.WAITING;
        if (!hash.equals(resourceHash(definition))) return ResourceProfiles.ItemState.REJECTED;
        var request = state.preparations.get(asset);
        return request != null && hash.equals(request.hash()) && ready(viewer, asset)
                ? ResourceProfiles.ItemState.READY : ResourceProfiles.ItemState.WAITING;
    }

    boolean prepareProfileAsset(UUID viewer, long epoch, ActionId asset, String hash) {
        thread();
        var state = viewers.get(viewer);
        if (state == null || state.epoch != epoch) return false;
        var definition = assets.get(asset);
        return definition != null && hash.equals(resourceHash(definition)) && queuePreparation(viewer, asset);
    }

    boolean pinProfileAsset(UUID viewer, long epoch, ActionId asset) {
        thread();
        var state = viewers.get(viewer);
        if (state == null || state.epoch != epoch) return false;
        state.profilePins.merge(asset, 1, Integer::sum);
        return true;
    }

    void unpinProfileAsset(UUID viewer, long epoch, ActionId asset) {
        thread();
        var state = viewers.get(viewer);
        if (state == null || state.epoch != epoch) return;
        var count = state.profilePins.get(asset);
        if (count == null) return;
        if (count > 1) {
            state.profilePins.put(asset, count - 1);
            return;
        }
        state.profilePins.remove(asset);
        if (!state.explicitPreparations.contains(asset)) stopPreparation(state, asset);
    }

    private static void stopPreparation(Viewer viewer, ActionId asset) {
        var request = viewer.preparations.remove(asset);
        viewer.ready.remove(asset);
        if (request == null) return;
        if (!viewer.pending.remove("prepare/" + asset, request) && viewer.version >= PREPARE_RELEASE_VERSION)
            viewer.pending.put("unprepare/" + asset, new VisualWire.Unprepare(asset, request.request()));
    }

    @Override
    public boolean ready(UUID id, ActionId asset) {
        thread();
        return version(id) >= 7 && viewers.get(id).ready.contains(asset);
    }


    public void assetReady(UUID id, Wire.VisualAssetReady ack) {
        thread();
        var v = viewers.get(id);
        if (v == null || v.version < 7 || v.epoch != ack.epoch()) return;
        var requested = v.preparations.get(ack.asset());
        if (requested == null || requested.request() != ack.request()
                || !requested.hash().equals(ack.hash())) return;
        if (ack.ready()) v.ready.add(ack.asset());
        else v.ready.remove(ack.asset());
    }

    @Override public Map<String, AudioBank> audioBanks(UUID viewer) {
        thread(); var v=viewers.get(viewer);
        return !supported(viewer) || v.version<10 ? Map.of() : Map.copyOf(v.audioBanks);
    }

    public void audioBankReady(UUID viewer, Wire.AudioBankReady ack) {
        thread(); var v=viewers.get(viewer);
        if (v==null || !supported(viewer) || v.version<10 || v.epoch!=ack.epoch()) return;
        if (!ack.ready()) { v.audioBanks.remove(ack.bank().namespace()); return; }
        if (v.audioBanks.size()<8 || v.audioBanks.containsKey(ack.bank().namespace()))
            v.audioBanks.put(ack.bank().namespace(),ack.bank());
    }

    @Override
    public boolean surfaceAt(UUID viewer, Surface surface, int elapsedMillis) {
        thread();
        if (version(viewer) < 7) return false;
        if (elapsedMillis < 0 || elapsedMillis > 60_000)
            throw new IllegalArgumentException("Surface age limit");
        var v = viewers.get(viewer);
        var instance = v.instances.get(surface.instance());
        if (instance == null || assets.get(instance.asset()).parts().stream()
                .noneMatch(part -> part.key().equals(surface.node()))) return false;
        var motion = new VisualWire.SurfaceMotion(surface, Math.max(0, clock.getAsLong() - elapsedMillis));
        String key = "animation/" + surface.instance() + "/surface/" + surface.node();
        v.animations.computeIfAbsent(surface.instance(), ignored -> new LinkedHashMap<>()).put(key, motion);
        v.pending.put(key, motion);
        return true;
    }

    @Override
    public boolean lease(UUID viewer, Collection<UUID> instances, int timeoutMillis) {
        thread();
        var lease = new VisualWire.Lease(List.copyOf(instances), timeoutMillis);
        if (version(viewer) < 7) return false;
        var v = viewers.get(viewer);
        long now = clock.getAsLong();
        // Unrelated expired leases are collected once per server tick. A renewed lease must
        // still reject an instance that already expired, even between two ticks.
        for (UUID id : lease.instances()) {
            Long deadline = v.leaseDeadlines.get(id);
            if (deadline != null && deadline <= now) remove(viewer, id);
        }
        if (!v.instances.keySet().containsAll(lease.instances())) return false;
        if (v.version >= 11) {
            for (UUID id : lease.instances()) {
                var current = v.instances.get(id);
                var sent = v.sentInstances.get(id);
                if (sent != null && sent.generation() == current.generation()) continue;
                // A first lease is always encoded with its Put in one internal/client batch.
                // Fail the optional lease synchronously if an unusually large instance cannot
                // fit instead of accepting it and leaving the queue blocked indefinitely.
                int putLength = VisualWire.encode(new VisualWire.Frame(v.epoch, v.sequence,
                        Math.max(0, now), new VisualWire.Put(current))).length;
                int leaseLength = VisualWire.encode(new VisualWire.Frame(v.epoch, v.sequence + 1,
                        Math.max(0, now), new VisualWire.Lease(List.of(id), timeoutMillis))).length;
                if (3 + 2 + putLength + 2 + leaseLength > InternalWire.MAX_PAYLOAD) return false;
            }
        }
        for (UUID id : lease.instances()) {
            v.leaseDeadlines.put(id, now + timeoutMillis);
            v.pendingLeases.put(id, timeoutMillis);v.pendingLeaseStamps.put(id,new Object());
        }
        return true;
    }

    private void expireLeases(UUID viewer, Viewer state, long now) {
        for (var entry : List.copyOf(state.leaseDeadlines.entrySet()))
            if (entry.getValue() <= now) remove(viewer, entry.getKey());
    }

    @Override
    public int version(UUID id) {
        thread();
        return supported(id) ? viewers.get(id).version : 0;
    }

    @Override
    public boolean heldMask(UUID id, HeldMask mask) {
        thread();
        if (version(id) < 2) return false;
        var v = viewers.get(id);
        var instance = v.instances.get(mask.instance());
        if (instance == null || instance.attachment().target() != Target.ENTITY) return false;
        String namespace = instance.asset().value().split(":", 2)[0];
        if (!mask.tagKey().startsWith(namespace + ":"))
            throw new IllegalArgumentException("Held mask namespace ownership");
        if (mask.equals(v.masks.get(mask.instance()))) return true;
        v.masks.put(mask.instance(), mask);
        v.pending.put("mask/" + mask.instance(), new VisualWire.Mask(mask));
        return true;
    }

    @Override
    public boolean heldPose(UUID id, HeldPose pose) {
        thread();
        if (version(id) < 3) return false;
        var v = viewers.get(id);
        if (!v.masks.containsKey(pose.instance())) return false;
        if (!pose.equals(v.poses.put(pose.instance(), pose)))
            v.pending.put("pose/" + pose.instance(), new VisualWire.Pose(pose));
        return true;
    }

    @Override
    public boolean registerMesh(VisualMesh.Asset mesh) {
        thread();
        Objects.requireNonNull(mesh);
        if (meshes.containsKey(mesh.id()))
            throw new IllegalArgumentException("Mesh already registered");
        var chunks = VisualMeshAssembly.chunks(mesh);
        int size = chunks.stream().mapToInt(c -> c.bytes().length).sum();
        if (meshes.size() >= REGISTRY_ASSETS
                || (long) meshBytes + size > REGISTRY_BYTES)
            throw new IllegalStateException("Mesh registry budget");
        meshes.put(mesh.id(), chunks);
        // The item may have been used before a mesh with this ID became available.
        for (var asset : modelConsumers.getOrDefault(mesh.id().value(), Set.of())) {
            referenceCache.remove(asset);
            definitionDigests.remove(asset);
        }
        meshSizes.put(mesh.id(), size);
        meshBytes += size;
        return true;
    }

    @Override
    public void unregisterMesh(ActionId id) { unregisterMeshes(List.of(id)); }

    public void unregisterMeshes(Collection<ActionId> ids) {
        thread();
        var targets = new HashSet<>(ids); targets.retainAll(meshes.keySet());
        if (targets.isEmpty()) return;
        var affected = new ArrayList<ActionId>();
        for (var asset : assets.values()) if (!Collections.disjoint(references(asset), targets)) affected.add(asset.id());
        removeAssets(affected);
        for (var id : targets) {
            meshes.remove(id);
            int size = meshSizes.remove(id);
            meshBytes -= size;
            for (var v : viewers.values()) {
                if (v.version >= DEFINITION_RETIREMENT_VERSION) forgetMesh(v, id);
                else if (v.requestedMeshes.contains(id)) v.retiredMeshes.putIfAbsent(id, size);
            }
        }
    }

    private Set<ActionId> references(Asset asset) {
        var cached = referenceCache.get(asset.id());
        if (cached != null) return cached;
        var ids = new LinkedHashSet<ActionId>();
        for (var part : asset.parts())
            for (var model : part.models()) {
                if (model.item().length() > 128) continue;
                var id = new ActionId(model.item());
                if (meshes.containsKey(id)) {
                    if (part.kind() != Kind.MODEL)
                        throw new IllegalArgumentException("Mesh resource cannot be a ribbon");
                    ids.add(id);
                }
            }
        var result = Collections.unmodifiableSet(ids);
        referenceCache.put(asset.id(), result);
        return result;
    }

    private void queueMeshes(Viewer v, Asset asset) {
        if (v.version < 3) return;
        for (var id : references(asset))
            if (v.requestedMeshes.add(id)) {
                var chunks = meshes.get(id);
                if (v.version >= 13 && v.cachedHashes.contains(chunks.getFirst().sha256()))
                    v.pending.put("mesh/" + id, new VisualWire.MeshReference(id, chunks.getFirst().sha256()));
                else for (var c : chunks) v.pending.put("mesh/" + id + "/" + c.index(), c);
            }
    }

    private boolean admitResources(UUID id, Viewer v, Asset incoming) {
        boolean retired = !v.retiredAssets.isEmpty() || !v.retiredMeshes.isEmpty();
        boolean reuse = retired && (v.retiredAssets.contains(incoming.id())
                || !Collections.disjoint(references(incoming), v.retiredMeshes.keySet()));
        // A cleanup snapshot resets every acknowledged preparation and loses unsent scene cues.
        // Only reclaim when the incoming definition actually needs its space or an old ID.
        if (!reuse && canQueue(v, incoming)) return true;
        if (!retired && v.version < 13) return false;

        // A live set that cannot fit must not continuously clear other working effects.
        var activeAssets = new HashSet<ActionId>();
        for (var instance : v.instances.values()) activeAssets.add(instance.asset());
        for (ActionId pinned : v.profilePins.keySet())
            if (assets.containsKey(pinned)) activeAssets.add(pinned);
        activeAssets.add(incoming.id());
        var activeMeshes = new HashSet<ActionId>();
        for (var key : activeAssets) activeMeshes.addAll(references(assets.get(key)));
        int limit = VisualMeshAssembly.assetLimit(v.version);
        if (activeAssets.size() > limit || activeMeshes.size() > limit ||
                activeMeshes.stream().mapToLong(key -> meshSizes.getOrDefault(key, 0)).sum()
                        > VisualMeshAssembly.byteLimit(v.version)) return false;
        if (v.version >= DEFINITION_RETIREMENT_VERSION)
            return reclaimUnused(v, incoming, activeAssets);
        v.preparations.keySet().removeIf(asset -> !activeAssets.contains(asset));
        v.explicitPreparations.retainAll(v.preparations.keySet());
        v.ready.retainAll(v.preparations.keySet());
        snapshot(id);
        return canQueue(v, incoming);
    }

    private boolean reclaimUnused(Viewer viewer, Asset incoming, Set<ActionId> protectedAssets) {
        var candidates = residentAssets(viewer);
        candidates.add(incoming.id());
        var references = new HashMap<ActionId, Integer>();
        for (ActionId id : candidates)
            for (ActionId mesh : references(assets.get(id))) references.merge(mesh, 1, Integer::sum);
        Set<ActionId> retainedMeshes = references.keySet();
        long bytes = retainedMeshes.stream().mapToLong(id -> meshSizes.getOrDefault(id, 0)).sum();
        int limit = VisualMeshAssembly.assetLimit(viewer.version);
        int byteLimit = VisualMeshAssembly.byteLimit(viewer.version);
        var discarded = new ArrayList<ActionId>();
        int remaining = candidates.size();
        for (ActionId id : candidates) {
            if (remaining <= limit && retainedMeshes.size() <= limit && bytes <= byteLimit) break;
            if (protectedAssets.contains(id)) continue;
            discarded.add(id);
            remaining--;
            for (ActionId mesh : references(assets.get(id))) {
                int count = references.get(mesh);
                if (count > 1) references.put(mesh, count - 1);
                else {
                    references.remove(mesh);
                    bytes -= meshSizes.getOrDefault(mesh, 0);
                }
            }
        }
        if (remaining > limit || retainedMeshes.size() > limit || bytes > byteLimit) return false;
        for (ActionId id : discarded) forgetAsset(viewer, id);
        var obsolete = new HashSet<>(viewer.requestedMeshes);
        obsolete.addAll(viewer.knownMeshes);
        obsolete.removeAll(retainedMeshes);
        for (ActionId mesh : obsolete) forgetMesh(viewer, mesh);
        return canQueue(viewer, incoming);
    }

    private static Set<ActionId> residentAssets(Viewer viewer) {
        var definitions = new LinkedHashSet<>(viewer.knownAssets);
        for (var operation : viewer.pending.values())
            if (operation instanceof VisualWire.Define define) definitions.add(define.asset().id());
        return definitions;
    }

    void forgetViewerAsset(UUID viewerId, ActionId asset) {
        thread();
        var viewer = viewers.get(viewerId);
        if (viewer == null || viewer.version < DEFINITION_RETIREMENT_VERSION) return;
        for (var instance : List.copyOf(viewer.instances.values()))
            if (instance.asset().equals(asset)) remove(viewerId, instance.id());
        forgetAsset(viewer, asset);
    }

    void forgetViewerMesh(UUID viewerId, ActionId mesh) {
        thread();
        var viewer = viewers.get(viewerId);
        if (viewer != null && viewer.version >= DEFINITION_RETIREMENT_VERSION) forgetMesh(viewer, mesh);
    }

    private static void forgetAsset(Viewer viewer, ActionId id) {
        boolean resident = viewer.knownAssets.remove(id);
        var definition = viewer.pending.remove("asset/" + id);
        viewer.explicitPreparations.remove(id);
        stopPreparation(viewer, id);
        viewer.pending.remove("unprepare/" + id);
        if (resident || definition != null)
            viewer.pending.put("forget-asset/" + id, new VisualWire.ForgetAsset(id));
    }

    private static void forgetMesh(Viewer viewer, ActionId id) {
        boolean requested = viewer.requestedMeshes.remove(id);
        boolean resident = viewer.knownMeshes.remove(id);
        if (!requested && !resident) return;
        viewer.pending.entrySet().removeIf(entry ->
                entry.getValue() instanceof VisualWire.MeshChunk chunk && chunk.id().equals(id)
                || entry.getValue() instanceof VisualWire.MeshReference ref && ref.id().equals(id));
        viewer.pending.put("forget-mesh/" + id, new VisualWire.ForgetMesh(id));
    }

    /** Account for resources already cached or queued, including no-longer-visible assets. */
    private boolean canQueue(Viewer v, Asset asset) {
        // Immutable assets already admitted for this viewer cannot grow on each animation update.
        var references = references(asset);
        if ((v.knownAssets.contains(asset.id()) || v.pending.containsKey("asset/" + asset.id()))
                && v.requestedMeshes.containsAll(references)) return true;
        var definitions = residentAssets(v);
        definitions.add(asset.id());
        int limit = VisualMeshAssembly.assetLimit(v.version);
        if (definitions.size()>limit) return false;
        var requested = new HashSet<>(v.requestedMeshes); requested.addAll(v.knownMeshes); requested.addAll(references);
        if (requested.size()>limit) return false;
        long bytes=0;
        for (var id : requested) bytes += v.retiredMeshes.getOrDefault(id, meshSizes.getOrDefault(id, 0));
        return bytes<=VisualMeshAssembly.byteLimit(v.version);
    }

    public void disconnect(UUID id) {
        thread();
        if(resourcePreparation!=null)resourcePreparation.cancelViewer(id);
        viewers.remove(id);
    }

    @Override
    public boolean supported(UUID id) {
        thread();
        return active.test(id) && viewers.containsKey(id);
    }

    @Override
    public void register(Asset asset) {
        thread();
        Objects.requireNonNull(asset);
        if (assets.containsKey(asset.id()))
            throw new IllegalArgumentException("Visual asset already registered");
        if (assets.size() >= REGISTRY_ASSETS) throw new IllegalStateException("Visual asset registry limit");
        VisualWire.encode(new VisualWire.Frame(0, 0, 0, new VisualWire.Define(asset)));
        definitionDigests.remove(asset.id());
        assets.put(asset.id(), asset);
        for (var part : asset.parts()) for (var model : part.models()) {
            if (model.item().length() <= 128)
                modelConsumers.computeIfAbsent(model.item(), ignored -> new HashSet<>()).add(asset.id());
        }
    }

    @Override
    public void unregister(ActionId id) { unregisterAssets(List.of(id)); }

    public void unregisterAssets(Collection<ActionId> ids) {
        thread();
        removeAssets(ids);
    }

    private void removeAssets(Collection<ActionId> ids) {
        for (ActionId id : ids) {
            var asset = assets.remove(id);
            if (asset == null) continue;
            for (var part : asset.parts()) for (var model : part.models()) {
                var consumers = modelConsumers.get(model.item());
                if (consumers != null && consumers.remove(id) && consumers.isEmpty())
                    modelConsumers.remove(model.item());
            }
            referenceCache.remove(id);
            definitionDigests.remove(id);
            for (var e : viewers.entrySet()) {
                var v = e.getValue();
                for (var i : List.copyOf(v.instances.values())) if (i.asset().equals(id)) remove(e.getKey(), i.id());
                if (v.version >= DEFINITION_RETIREMENT_VERSION) forgetAsset(v, id);
                else {
                    v.explicitPreparations.remove(id);
                    stopPreparation(v, id);
                    if (v.knownAssets.contains(id) || v.pending.containsKey("asset/" + id))
                        v.retiredAssets.add(id);
                }
            }
        }
    }

    @Override
    public boolean put(UUID viewer, Instance instance) {
        thread();
        if (!supported(viewer)) {
            rejected++;
            return false;
        }
        var v = viewers.get(viewer);
        if (instance.attachment().bone() == Bone.MOB_BODY && v.version < Visuals.MOB_BODY_VERSION) {
            rejected++;
            return false;
        }
        var asset = assets.get(instance.asset());
        if (asset == null) throw new IllegalArgumentException("Unregistered visual asset");
        if (!admitResources(viewer, v, asset)) { rejected++; return false; }
        if (v.version < 9 && (VisualWire.bodyRoots(asset) || VisualWire.bodyRoots(instance))) {
            rejected++;
            return false;
        }
        if (v.version < 7 && asset.parts().stream().anyMatch(part -> part.view() == View.FIRST_PERSON)) {
            rejected++;
            return false;
        }
        if (v.version < 4
                && (VisualWire.equipmentSockets(asset) || VisualWire.equipmentSockets(instance))) {
            rejected++;
            return false;
        }
        if (v.version < 3 && !references(asset).isEmpty()) {
            rejected++;
            return false;
        }
        long prior = v.generations.getOrDefault(instance.id(), 0L);
        if (instance.generation() < prior
                || instance.generation() == prior && !v.instances.containsKey(instance.id())) {
            rejected++;
            return false;
        }
        if (!v.instances.containsKey(instance.id()) && v.instances.size() >= (v.version >= 9 ? Visuals.MAX_INSTANCES : 64)) {
            rejected++;
            return false;
        }
        var previous = v.instances.get(instance.id());
        if (instance.equals(previous)) return true;
        // An update containing only a transform has the same bounded wire structure as the
        // previously accepted instance. Transform constructors already validate every number.
        // Keep the full encoding check whenever any string, node or attachment may have changed.
        if (previous == null || !previous.asset().equals(instance.asset())
                || !previous.attachment().equals(instance.attachment())
                || !previous.nodes().equals(instance.nodes()))
            VisualWire.encode(new VisualWire.Frame(0, 0, 0, new VisualWire.Put(instance)));
        boolean structural = previous == null
                || !previous.asset().equals(instance.asset())
                || !previous.attachment().equals(instance.attachment())
                || instance.nodes().stream().flatMap(n -> n.path().stream())
                        .anyMatch(a -> a.target() == Target.NODE);
        if (structural) {
            int nextParts = v.drawableParts - v.instanceParts.getOrDefault(instance.id(), 0)
                    + VisualBudgets.parts(asset);
            if (nextParts > VisualBudgets.drawableParts(v.version)) {
                rejected++;
                return false;
            }
            boolean independentNew = previous == null
                    && instance.attachment().target() != Target.NODE
                    && instance.nodes().stream().flatMap(n -> n.path().stream())
                            .noneMatch(a -> a.target() == Target.NODE);
            if (independentNew) {
                // Existing valid instances cannot reference an ID that did not exist yet.
                // Validate this independent root without re-sorting the entire scene.
                validate(v.instances, instance, instance);
            } else {
                var candidate = new LinkedHashMap<>(v.instances);
                candidate.put(instance.id(), instance);
                validate(candidate, instance, previous);
            }
        } else validate(v.instances, instance, previous);
        if (instance.generation() > prior) {
            v.leaseDeadlines.remove(instance.id());
            v.pendingLeases.remove(instance.id());v.pendingLeaseStamps.remove(instance.id());
            var oldAnimations = v.animations.remove(instance.id());
            if (oldAnimations != null)
                for (String key : oldAnimations.keySet()) v.pending.remove(key);
        }
        if (previous == null
                || instance.generation() > prior
                || !previous.asset().equals(instance.asset())
                || !previous.attachment().sameSource(instance.attachment())) {
            removeNodeStates(v, instance.id());
            v.presentations.remove(instance.id());
            v.pending.remove("presentation/" + instance.id());
            v.masks.remove(instance.id());
            v.pending.remove("mask/" + instance.id());
            v.poses.remove(instance.id());
            v.pending.remove("pose/" + instance.id());
        }
        boolean parentPathsMayChange = structural || previous != null
                && previous.nodes().stream().flatMap(n -> n.path().stream())
                        .anyMatch(a -> a.target() == Target.NODE);
        if (parentPathsMayChange) {
            if (previous != null) unindexParents(v, previous);
            indexParents(v, instance);
        }
        v.instances.put(instance.id(), instance);
        if (previous == null || !previous.asset().equals(instance.asset())) {
            int parts = VisualBudgets.parts(asset);
            v.drawableParts += parts - v.instanceParts.getOrDefault(instance.id(), 0);
            v.instanceParts.put(instance.id(), parts);
        }
        v.generations.put(instance.id(), instance.generation());
        queueMeshes(v, asset);
        if (!v.knownAssets.contains(asset.id()))
            v.pending.put("asset/" + asset.id(), new VisualWire.Define(asset));
        v.pending.remove("instance/" + instance.id());
        v.pending.put("instance/" + instance.id(), new VisualWire.Put(instance));
        if (previous != null && previous.attachment().sameSource(instance.attachment()) && !previous.attachment().equals(instance.attachment())) {
            var materials = v.materials.get(instance.id());
            if (materials != null) materials.values().forEach(material ->
                    v.pending.put("material/" + instance.id() + "/" + material.node(), new VisualWire.MaterialState(material)));
            var tints = v.tints.get(instance.id());
            if (tints != null) tints.values().forEach(tint ->
                    v.pending.put("tint/" + instance.id() + "/" + tint.node(), new VisualWire.TintState(tint)));
        }
        if (v.generations.size() > 512) snapshot(viewer);
        return true;
    }

    private void validate(Map<UUID, Instance> candidates, Instance changed, Instance previous) {
        boolean structural =
                previous == null
                        || !previous.asset().equals(changed.asset())
                        || !previous.attachment().equals(changed.attachment())
                        || changed.nodes().stream()
                                .flatMap(n -> n.path().stream())
                                .anyMatch(a -> a.target() == Target.NODE);
        if (structural) ordered(candidates);
        Collection<Instance> checked = structural ? candidates.values() : List.of(changed);
        for (var instance : checked) {
            var definition = assets.get(instance.asset());
            if (definition == null) throw new IllegalArgumentException("Missing visual asset");
            var parts = new HashMap<String, Part>();
            for (var part : definition.parts()) parts.put(part.key(), part);
            attachmentValid(candidates, instance.id(), instance.attachment());
            for (var node : instance.nodes()) {
                var part = parts.get(node.key());
                if (part == null
                        || node.model() >= part.models().size()
                        || node.tip() >= part.models().size())
                    throw new IllegalArgumentException("Unknown visual node or model index");
                for (var attachment : node.path())
                    attachmentValid(candidates, instance.id(), attachment);
            }
        }
    }

    private void attachmentValid(Map<UUID, Instance> candidates, UUID own, Attachment attachment) {
        if (attachment.target() != Target.NODE) return;
        UUID id = attachment.parent();
        var seen = new HashSet<UUID>();
        seen.add(own);
        for (int depth = 0; depth < 8; depth++) {
            if (!seen.add(id)) throw new IllegalArgumentException("Cyclic visual attachment");
            var parent = candidates.get(id);
            if (parent == null) throw new IllegalArgumentException("Missing visual parent");
            if (depth == 0
                    && assets.get(parent.asset()).parts().stream()
                            .noneMatch(n -> n.key().equals(attachment.node())))
                throw new IllegalArgumentException("Unknown parent visual node");
            if (parent.attachment().target() != Target.NODE) return;
            id = parent.attachment().parent();
        }
        throw new IllegalArgumentException("Visual attachment nesting limit");
    }

    private static List<Instance> ordered(Map<UUID, Instance> values) {
        var remaining = new LinkedHashMap<>(values);
        var ordered = new ArrayList<Instance>();
        var done = new HashSet<UUID>();
        while (!remaining.isEmpty()) {
            int before = remaining.size();
            for (var i : List.copyOf(remaining.values())) {
                var references = new ArrayList<Attachment>();
                references.add(i.attachment());
                for (var n : i.nodes()) references.addAll(n.path());
                if (references.stream()
                        .filter(a -> a.target() == Target.NODE)
                        .allMatch(a -> done.contains(a.parent()))) {
                    ordered.add(i);
                    done.add(i.id());
                    remaining.remove(i.id());
                }
            }
            if (remaining.size() == before)
                throw new IllegalArgumentException("Missing parent or cyclic visual attachment");
        }
        return ordered;
    }

    @Override
    public boolean animate(UUID viewer, Animation animation) {
        return animate(viewer, animation, new VisualWire.Animate(animation));
    }

    @Override
    public boolean animateAt(UUID viewer, Animation animation, int elapsedMillis) {
        if (version(viewer) < 5) return false;
        if (elapsedMillis < 0 || elapsedMillis > 60_000)
            throw new IllegalArgumentException("Animation age limit");
        return animate(
                viewer,
                animation,
                new VisualWire.TimedAnimate(
                        animation, Math.max(0, clock.getAsLong() - elapsedMillis)));
    }

    private boolean animate(UUID viewer, Animation animation, VisualWire.Operation operation) {
        thread();
        if (!supported(viewer)) return false;
        var v = viewers.get(viewer);
        var instance = v.instances.get(animation.instance());
        if (instance == null) return false;
        if (assets.get(instance.asset()).parts().stream()
                .noneMatch(n -> n.key().equals(animation.node())))
            throw new IllegalArgumentException("Unknown animation node");
        String key = "animation/" + instance.id() + "/" + animation.node();
        v.animations
                .computeIfAbsent(instance.id(), id -> new LinkedHashMap<>())
                .put(key, operation);
        v.pending.put(key, operation);
        return true;
    }

    @Override
    public boolean cue(UUID viewer, Cue cue) {
        if (version(viewer) < 5) return false;
        var v = viewers.get(viewer);
        if (v.recentCues.contains(cue.id())) return true;
        if (v.cues.size() >= 16 || v.bytes > BYTES_PER_SECOND - 1024) return false;
        v.cues.put(cue.id(), new VisualWire.CueEvent(cue));
        v.recentCues.add(cue.id());
        if (v.recentCues.size() > 128) v.recentCues.removeFirst();
        return true;
    }

    @Override
    public void remove(UUID viewer, UUID id) {
        thread();
        var v = viewers.get(viewer);
        if (v == null) return;
        var old = v.instances.remove(id);
        if (old == null) return;
        v.drawableParts -= v.instanceParts.remove(id);
        unindexParents(v, old);
        var children = v.children.remove(id);
        v.leaseDeadlines.remove(id);
        v.pendingLeases.remove(id);v.pendingLeaseStamps.remove(id);
        var animations = v.animations.remove(id);
        if (animations != null) animations.keySet().forEach(v.pending::remove);
        removeNodeStates(v, id);
        v.presentations.remove(id);
        v.pending.remove("presentation/" + id);
        v.masks.remove(id);
        v.pending.remove("mask/" + id);
        v.poses.remove(id);
        v.pending.remove("pose/" + id);
        v.pending.put("instance/" + id, new VisualWire.Remove(id, old.generation()));
        if (children != null)
            for (UUID child : List.copyOf(children)) remove(viewer, child);
    }

    private static Set<UUID> parents(Instance instance) {
        var result = new HashSet<UUID>();
        if (instance.attachment().target() == Target.NODE) result.add(instance.attachment().parent());
        for (var node : instance.nodes()) for (var attachment : node.path())
            if (attachment.target() == Target.NODE) result.add(attachment.parent());
        return result;
    }

    private static void indexParents(Viewer viewer, Instance instance) {
        for (UUID parent : parents(instance))
            viewer.children.computeIfAbsent(parent, ignored -> new LinkedHashSet<>()).add(instance.id());
    }

    private static void unindexParents(Viewer viewer, Instance instance) {
        for (UUID parent : parents(instance)) {
            var children = viewer.children.get(parent);
            if (children == null) continue;
            children.remove(instance.id());
            if (children.isEmpty()) viewer.children.remove(parent);
        }
    }

    private static void removeNodeStates(Viewer viewer, UUID instance) {
        var materials = viewer.materials.remove(instance);
        if (materials != null) for (String node : materials.keySet())
            viewer.pending.remove("material/" + instance + "/" + node);
        var tints = viewer.tints.remove(instance);
        if (tints != null) for (String node : tints.keySet())
            viewer.pending.remove("tint/" + instance + "/" + node);
    }

    @Override
    public void snapshot(UUID viewer) {
        thread();
        var v = viewers.get(viewer);
        if (v == null) return;
        snapshots++;
        v.sceneRevision++;
        long now = clock.getAsLong();
        expireLeases(viewer, v, now);
        var resourcePending = new LinkedHashMap<String, VisualWire.Operation>();
        v.pending.forEach((key, op) -> {
            if (op instanceof VisualWire.ResourceChunk || op instanceof VisualWire.ResourceReference
                    || op instanceof VisualWire.ResourceRelease
                    || op instanceof VisualWire.AudioPlay) resourcePending.put(key, op);
        });
        v.pending.clear();
        v.pending.putAll(resourcePending);
        v.pendingLeases.clear();v.pendingLeaseStamps.clear();
        v.timedTrackTemplates.clear();
        v.knownAssets.clear();
        v.knownMeshes.clear();
        v.retiredAssets.clear();
        v.retiredMeshes.clear();
        v.requestedMeshes.clear();
        v.sentInstances.clear();
        v.pending.put("clear", new VisualWire.Clear());
        v.ready.clear();
        var preparedIds = List.copyOf(v.preparations.keySet());
        v.preparations.clear();
        var used = new LinkedHashSet<ActionId>(preparedIds);
        for (var instance : v.instances.values()) used.add(instance.asset());
        for (var id : used) {
            queueMeshes(v, assets.get(id));
            v.pending.put("asset/" + id, new VisualWire.Define(assets.get(id)));
        }
        for (var id : preparedIds) queuePreparation(viewer, id);
        for (var instance : v.children.isEmpty() ? v.instances.values() : ordered(v.instances))
            v.pending.put("instance/" + instance.id(), new VisualWire.Put(instance));
        for (var animations : v.animations.values()) v.pending.putAll(animations);
        for (var materials : v.materials.values())
            for (var material : materials.values())
                v.pending.put("material/" + material.instance() + "/" + material.node(), new VisualWire.MaterialState(material));
        for (var tints : v.tints.values())
            for (var tint : tints.values())
                v.pending.put("tint/" + tint.instance() + "/" + tint.node(), new VisualWire.TintState(tint));
        for (var presentation : v.presentations.values())
            v.pending.put("presentation/" + presentation.instance(), new VisualWire.Present(presentation));
        for (var mask : v.masks.values())
            v.pending.put("mask/" + mask.instance(), new VisualWire.Mask(mask));
        for (var pose : v.poses.values())
            v.pending.put("pose/" + pose.instance(), new VisualWire.Pose(pose));
        for (var lease : v.leaseDeadlines.entrySet()) {
            v.pendingLeases.put(lease.getKey(), (int) Math.clamp(lease.getValue() - now, 1000, 30_000));v.pendingLeaseStamps.put(lease.getKey(),new Object());}
        v.generations.keySet().retainAll(v.instances.keySet());
        v.snapshot = true;
    }

    private int outboundRotation;private boolean outboundClosed;private ProtectedDispatch protectedDispatch;
    void protectedDispatch(ProtectedDispatch dispatch){thread();if(!viewers.isEmpty())throw new IllegalStateException("Configure dispatch before viewers");protectedDispatch=Objects.requireNonNull(dispatch);}
    public void tick() {
        thread();if(outboundClosed)return;
        long now = clock.getAsLong();
        if(resourcePreparation!=null){resourcePreparation.reap();resourcePreparation.retainTransfers(viewers.values().stream().flatMap(v->v.resourceTransfers.values().stream()).toList());}
        var outboundOrder=new ArrayList<>(viewers.entrySet());if(resourcePreparation!=null&&!outboundOrder.isEmpty()){Collections.rotate(outboundOrder,-Math.floorMod(outboundRotation,outboundOrder.size()));outboundRotation=(outboundRotation+1)%outboundOrder.size();}
        int bulkBytes=0,bulkFrames=0;
        for (var e : outboundOrder) {
            UUID id = e.getKey();
            var v = e.getValue();
            if (!active.test(id)) {
                viewers.remove(id,v);
                continue;
            }
            if(viewers.get(id)!=v)continue;
            expireLeases(id, v, now);
            if(!v.protectedAttempts.isEmpty())continue;
            v.audioDeadlines.entrySet().removeIf(entry -> {
                if (now < entry.getValue()) return false;
                v.pending.remove(entry.getKey());
                return true;
            });
            if (now - v.window >= 1000) {
                v.window = now;
                v.bytes = 0;
                v.wideResourceBytes = 0;
            }
            for (var deadline : List.copyOf(v.resourceDeadlines.entrySet())) {
                if (v.relayedResources || now < deadline.getValue()) continue;
                String hash = v.resourceBundles.get(deadline.getKey());
                v.resourceDeadlines.remove(deadline.getKey());
                if (hash != null && !hash.equals(v.readyResourceBundles.get(deadline.getKey()))) {
                    resourceReady(id, v.epoch, deadline.getKey(), hash, false);
                    v.resourceFailures.put(deadline.getKey(),ResourceFailure.ACK_TIMEOUT);
                }
            }
            for (var entry : List.copyOf(v.resourceRetries.entrySet())) {
                if (entry.getValue().at() > now) continue;
                v.resourceRetries.remove(entry.getKey());
                var bundle = bundles.get(entry.getValue().hash());
                if (bundle != null) installBundle(id, entry.getKey(), bundle.prepared());
                else v.resourceFailures.put(entry.getKey(),ResourceFailure.ARCHIVE_UNAVAILABLE);
            }
            if (v.pending.isEmpty() && v.cues.isEmpty() && v.pendingLeases.isEmpty() && v.resourceTransfers.isEmpty()) {
                if (now - v.lastSent < 1000) continue;
                v.pending.put("heartbeat", new VisualWire.Heartbeat());
            }
            int assemblySlots = 0;
            boolean allowBundleChunks = allowBundleBulk.test(id);
            for (var transfer : List.copyOf(v.resourceTransfers.values())) {
                if (transfer.next >= transfer.count && transfer.queued == 0) {
                    v.resourceTransfers.remove(transfer.namespace);
                    continue;
                }
                // Count assembly lifetime through submission of the final queued chunk, not ACK lifetime.
                if (allowBundleChunks && assemblySlots++ < 2) queueResourceChunks(id, v, transfer);
            }
            var orderedPending = new LinkedHashMap<String, VisualWire.Operation>();
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.Clear)
                    orderedPending.put(entry.getKey(), entry.getValue());
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.Remove)
                    orderedPending.put(entry.getKey(), entry.getValue());
            // Renew already-published instances before bulk resource traffic. The old ordering
            // put every lease after all meshes and stopped at the first over-budget frame,
            // starving renewals despite the reserved priority bandwidth.
            var renewalGroups = new LinkedHashMap<Integer, List<UUID>>();
            var published = new HashSet<UUID>();
            for (var lease : v.pendingLeases.entrySet()) {
                var sent = v.sentInstances.get(lease.getKey());
                var current = v.instances.get(lease.getKey());
                if (sent != null && current != null && sent.generation() == current.generation()) {
                    renewalGroups.computeIfAbsent(lease.getValue(), ignored -> new ArrayList<>()).add(lease.getKey());
                    published.add(lease.getKey());
                }
            }
            for (var lease : renewalGroups.entrySet())
                orderedPending.put("lease/renew/" + lease.getKey(), new VisualWire.Lease(lease.getValue(), lease.getKey()));
            if (v.version >= 6 && v.cues.size() > 1) {
                orderedPending.put(
                        "cue-batch",
                        new VisualWire.CueBatch(
                                v.cues.values().stream().map(VisualWire.CueEvent::cue).toList()));
            } else v.cues.forEach((key, cue) -> orderedPending.put("cue/" + key, cue));
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.AudioPlay)
                    orderedPending.put(entry.getKey(), entry.getValue());
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.ForgetAsset)
                    orderedPending.put(entry.getKey(), entry.getValue());
            // One protected batch bounds how far a direct request can go past its priority allowance.
            boolean prioritizeDirectPreparation = protectedDispatch != null
                    && v.bytes < DIRECT_PREPARATION_PRIORITY_BYTES && !v.explicitPreparations.isEmpty();
            boolean prioritizePreparedInstance = prioritizeDirectPreparation && v.children.isEmpty();
            VisualWire.Prepare directPreparation = null;
            VisualWire.Put preparedInstance = null;
            for (var entry : v.pending.entrySet()) {
                var operation = entry.getValue();
                if (operation instanceof VisualWire.ForgetMesh || operation instanceof VisualWire.ResourceRelease)
                    orderedPending.put(entry.getKey(), operation);
                else if (readyInstanceAnimation(v, operation))
                    orderedPending.put(entry.getKey(), operation);
                else if (prioritizeDirectPreparation && directPreparation == null && operation instanceof VisualWire.Prepare prepare
                        && v.explicitPreparations.contains(prepare.asset()))
                    directPreparation = prepare;
                else if (prioritizePreparedInstance && preparedInstance == null && operation instanceof VisualWire.Put put
                        && v.explicitPreparations.contains(put.instance().asset()) && v.ready.contains(put.instance().asset())
                        && v.knownAssets.contains(put.instance().asset()) && !v.sentInstances.containsKey(put.instance().id()))
                    preparedInstance = put;
            }
            if (preparedInstance != null) {
                orderInstancePut(v, orderedPending, published, preparedInstance);
                var animations = v.animations.get(preparedInstance.instance().id());
                if (animations != null) {
                    for (var key : animations.keySet()) {
                        var animation = v.pending.get(key);
                        if (animation != null) orderedPending.put(key, animation);
                    }
                }
            }
            if (directPreparation != null) orderDirectPreparation(v, orderedPending, directPreparation);
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.MeshChunk || entry.getValue() instanceof VisualWire.MeshReference)
                    orderedPending.put(entry.getKey(), entry.getValue());
            for (var entry : v.pending.entrySet())
                if (entry.getValue() instanceof VisualWire.Define)
                    orderedPending.put(entry.getKey(), entry.getValue());
            for (var instance : v.children.isEmpty() ? v.instances.values() : ordered(v.instances)) {
                String key = "instance/" + instance.id();
                if (v.pending.get(key) instanceof VisualWire.Put put && put != preparedInstance)
                    orderInstancePut(v, orderedPending, published, put);
            }
            boolean wideResourcePending = false;
            for (var entry : v.pending.entrySet()) {
                if (entry.getValue() instanceof VisualWire.ResourceChunk chunk
                        && (!allowBundleChunks || chunk.chunkBytes() == VisualWire.ResourceChunk.WIDE_BYTES)) {
                    wideResourcePending |= allowBundleChunks;
                    continue;
                }
                orderedPending.putIfAbsent(entry.getKey(), entry.getValue());
            }
            if (wideResourcePending) {
                for (var entry : v.pending.entrySet()) {
                    if (entry.getValue() instanceof VisualWire.ResourceChunk chunk
                            && chunk.chunkBytes() == VisualWire.ResourceChunk.WIDE_BYTES)
                        orderedPending.putIfAbsent(entry.getKey(), chunk);
                }
            }
            for (var stale : List.copyOf(v.preparedResourceFrames.keySet())) if (!v.pending.containsValue(stale)) {
                v.preparedResourceFrames.remove(stale);
                var ticket = v.preparedResourceTickets.remove(stale);
                if (ticket != null) resourcePreparation.cancel(ticket);
            }
            var visualBatch = new ArrayList<byte[]>();
            var batchCommits=new ArrayList<java.util.function.LongConsumer>();
            var resourceAdmissions=new ArrayList<Runnable>();
            Map<TimedTrack, Integer> batchTemplates = protectedDispatch != null
                    && v.version >= Visuals.TIMED_TRACK_TEMPLATE_VERSION ? new HashMap<>() : null;
            long nextSequence=v.sequence;int budgetBytes=v.bytes, wideResourceBytes=v.wideResourceBytes;
            int batchBytes = 3; boolean batchCritical=true;
            int archivePackets = 0;
            boolean batchHasArchiveChunk = false;
            boolean normalBudgetBlocked = false;
            for (var entry : orderedPending.entrySet()) {
                VisualWire.Operation operation = entry.getValue();
                boolean wideResource = operation instanceof VisualWire.ResourceChunk chunk
                        && chunk.chunkBytes() == VisualWire.ResourceChunk.WIDE_BYTES;
                if (normalBudgetBlocked && !wideResource) continue;
                if (operation instanceof VisualWire.Put put) {
                    var old = v.sentInstances.get(put.instance().id());
                    var next = put.instance();
                    if (v.version >= 12 && old != null && old.generation() == next.generation()
                            && old.asset().equals(next.asset()) && old.attachment().equals(next.attachment())
                            && old.nodes().equals(next.nodes()) && !old.transform().equals(next.transform())) {
                        operation = new VisualWire.TransformUpdate(next.id(), next.generation(), next.transform());
                    }
                    if (old != null
                            && old.generation() == next.generation()
                            && old.asset().equals(next.asset())
                            && old.attachment().equals(next.attachment())
                            && old.transform().equals(next.transform())) {
                        var oldNodes = new HashMap<String, Node>();
                        for (var n : old.nodes()) oldNodes.put(n.key(), n);
                        var nextKeys = new HashSet<String>();
                        for (var n : next.nodes()) nextKeys.add(n.key());
                        var upserts =
                                next.nodes().stream()
                                        .filter(n -> !n.equals(oldNodes.get(n.key())))
                                        .toList();
                        var removes =
                                old.nodes().stream()
                                        .map(Node::key)
                                        .filter(key -> !nextKeys.contains(key))
                                        .toList();
                        if (upserts.isEmpty() && removes.isEmpty()) {
                            v.pending.remove(entry.getKey());
                            continue;
                        }
                        operation =
                                new VisualWire.Nodes(
                                        next.id(), next.generation(), upserts, removes);
                    }
                }
                TimedTrack newTemplate = null;
                if (batchTemplates != null && operation instanceof VisualWire.TimedAnimate timed) {
                    var track = new TimedTrack(timed.animation());
                    var slot = v.timedTrackTemplates.get(track);
                    if (slot == null) slot = batchTemplates.get(track);
                    if (slot != null) {
                        operation = new VisualWire.TimedTrackReference(slot, timed.animation().instance(),
                                timed.startedMillis());
                    } else {
                        int nextSlot = v.timedTrackTemplates.size() + batchTemplates.size();
                        if (nextSlot < VisualWire.TIMED_TRACK_TEMPLATE_LIMIT) {
                            newTemplate = track;
                            operation = new VisualWire.TimedTrackTemplate(nextSlot, timed);
                        }
                    }
                }
                var preparedResource=v.preparedResourceFrames.get(operation);
                byte[] payload=preparedResource==null?VisualWire.encode(new VisualWire.Frame(v.epoch,nextSequence,Math.max(0,now),operation)):preparedResource.frame(v.epoch,nextSequence,Math.max(0,now));
                int frameCost = payload.length + 3;
                boolean priorityOperation = operation instanceof VisualWire.CueEvent
                        || operation instanceof VisualWire.CueBatch || operation instanceof VisualWire.Clear
                        || operation instanceof VisualWire.Remove || operation instanceof VisualWire.Lease
                        || operation instanceof VisualWire.AudioPlay
                        || operation instanceof VisualWire.ForgetAsset || operation instanceof VisualWire.ForgetMesh
                        || operation instanceof VisualWire.ResourceRelease || readyInstanceAnimation(v, entry.getValue());
                if(protectedDispatch!=null&&!visualBatch.isEmpty()&&batchCritical&&!priorityOperation)break;
                if (wideResource) {
                    // Negotiated archives have a separate allowance after the live scene's priority traffic.
                    if (wideResourceBytes + frameCost > WIDE_RESOURCE_BYTES_PER_SECOND) break;
                } else {
                    if (!priorityOperation && budgetBytes + frameCost > BYTES_PER_SECOND - CUE_BYTE_RESERVE) {
                        // Keep the remaining scene operations ordered and give the independent archive
                        // allowance a turn even when a mesh or definition is waiting for its reset.
                        normalBudgetBlocked = true;
                        continue;
                    }
                    if (budgetBytes + frameCost > BYTES_PER_SECOND) break;
                }
                int firstLeasePayloadLength = -1;
                if(resourcePreparation!=null&&operation instanceof VisualWire.ResourceChunk&&
                        (bulkFrames>=64||bulkBytes+payload.length>1024*1024))break;
                if (operation instanceof VisualWire.Put put) {
                    var following = orderedPending.get("lease/first/" + put.instance().id());
                    if (following instanceof VisualWire.Lease firstLease) {
                        firstLeasePayloadLength = VisualWire.encode(new VisualWire.Frame(
                                v.epoch, nextSequence + 1, Math.max(0, now), firstLease)).length;
                        int leaseCost = firstLeasePayloadLength + 3;
                        if (budgetBytes + frameCost + leaseCost > BYTES_PER_SECOND) {
                            normalBudgetBlocked = true;
                            continue;
                        }
                    }
                }
                if (v.version >= 11) {
                    if (firstLeasePayloadLength >= 0) {
                        // Do not send a first Put in a different transport batch from its
                        // lease: a successful prefix and a failed suffix would strand it.
                        int pairBytes = 2 + payload.length + 2 + firstLeasePayloadLength;
                        if (3 + pairBytes > InternalWire.MAX_PAYLOAD) break;
                        if (!visualBatch.isEmpty() && (visualBatch.size() > 126
                                || batchBytes + pairBytes > InternalWire.MAX_PAYLOAD)) {
                            if(protectedDispatch!=null)break;
                            dispatchBatch(id,v,visualBatch,batchCommits);
                            visualBatch.clear();
                            batchBytes = 3;
                        }
                    }
                    if (!visualBatch.isEmpty() && (visualBatch.size() == 128 || batchBytes + 2 + payload.length > InternalWire.MAX_PAYLOAD)) {
                        if (protectedDispatch != null) {
                            if (!wideResource || preparedResource == null || !batchHasArchiveChunk
                                    || archivePackets >= WIDE_RESOURCE_WINDOW - 1) break;
                            boolean admitted = dispatchBatchPayload(id, v, visualBatch, batchCommits, batchCritical,
                                    () -> resourceAdmissions.forEach(Runnable::run), archivePackets > 0);
                            visualBatch.clear();
                            batchCommits.clear();
                            resourceAdmissions.clear();
                            if (!admitted) break;
                            archivePackets++;
                            batchHasArchiveChunk = false;
                            batchCritical = true;
                            if (batchTemplates != null) batchTemplates.clear();
                        } else dispatchBatch(id,v,visualBatch,batchCommits);
                        visualBatch.clear();
                        batchBytes = 3;
                    }
                    batchCritical &= priorityOperation;
                    batchHasArchiveChunk |= wideResource && preparedResource != null;
                    visualBatch.add(payload);
                    batchBytes += 2 + payload.length;
                }
                // A frame that did not fit in this viewer's protected batch did not consume
                // the global selection budget; leave that capacity to the next viewer.
                if(resourcePreparation!=null&&operation instanceof VisualWire.ResourceChunk){bulkFrames++;bulkBytes+=payload.length;}
                final var original=entry.getValue();final var sentOperation=operation;final var pendingKey=entry.getKey();final long committedSequence=nextSequence++;
                final var templateKey = newTemplate;
                if (sentOperation instanceof VisualWire.TimedTrackTemplate template)
                    batchTemplates.put(templateKey, template.slot());
                if(protectedDispatch!=null&&operation instanceof VisualWire.ResourceChunk){
                    var readyTicket=v.preparedResourceTickets.get(original);
                    if(readyTicket!=null)resourceAdmissions.add(()->{
                        // The protected lane already cloned the whole frame and reserved bounded output memory.
                        // Drop only this exact preparation; no progress/ACK/sequence commit occurs here.
                        if(v.preparedResourceTickets.remove(original,readyTicket)){
                            v.preparedResourceFrames.remove(original);resourcePreparation.consumed(readyTicket);
                        }
                    });
                }
                if (wideResource) wideResourceBytes += frameCost;
                else budgetBytes += frameCost;
                final Map<UUID,Object> leaseStamps=sentOperation instanceof VisualWire.Lease?new HashMap<>():Map.of();if(sentOperation instanceof VisualWire.Lease lease)for(UUID instance:lease.instances())leaseStamps.put(instance,v.pendingLeaseStamps.get(instance));
                long revision = v.sceneRevision;
                java.util.function.LongConsumer commit=dispatchedAt->{
                v.sequence=committedSequence+1;
                if (wideResource) v.wideResourceBytes += frameCost;
                else v.bytes += frameCost;
                sentBytes += frameCost;
                sentFrames++;
                v.lastSent = dispatchedAt;
                // The encrypted packet was actually sent, but a newer snapshot owns its replay
                // queue. Immutable chunks may be the very same object in both queues.
                // Bundles and one-shot cues survive scene snapshots explicitly.
                if (v.sceneRevision != revision && !(sentOperation instanceof VisualWire.ResourceChunk
                        || sentOperation instanceof VisualWire.ResourceReference
                        || sentOperation instanceof VisualWire.ResourceRelease
                        || sentOperation instanceof VisualWire.CueEvent || sentOperation instanceof VisualWire.CueBatch
                        || sentOperation instanceof VisualWire.AudioPlay)) return;
                if (sentOperation instanceof VisualWire.TimedTrackTemplate template)
                    v.timedTrackTemplates.put(templateKey, template.slot());
                if (original instanceof VisualWire.Put put)
                    v.sentInstances.put(put.instance().id(), put.instance());
                else if (original instanceof VisualWire.Remove removed)
                    v.sentInstances.remove(removed.instance());
                if (original instanceof VisualWire.Define defined && v.pending.get(pendingKey) == original)
                    v.knownAssets.add(defined.asset().id());
                if (sentOperation instanceof VisualWire.MeshChunk c && c.index() == c.count() - 1
                        && v.pending.get(pendingKey) == original)
                    v.knownMeshes.add(c.id());
                if (sentOperation instanceof VisualWire.MeshReference ref && v.pending.get(pendingKey) == original)
                    v.knownMeshes.add(ref.id());
                if (sentOperation instanceof VisualWire.ResourceChunk resource && v.pending.get(pendingKey) == original) {
                    var transfer = v.resourceTransfers.get(resource.namespace());
                    if (transfer != null && resource.sha256().equals(transfer.bundle.hash())) transfer.queued--;
                    if (resource.sha256().equals(v.resourceBundles.get(resource.namespace()))) {
                        rememberResource(v, resource.namespace(), new ResourceProgress(
                                resource.offset() + resource.payloadBytes(), resource.totalBytes()));
                        if (!resource.sha256().equals(v.readyResourceBundles.get(resource.namespace())))
                            v.resourceDeadlines.put(resource.namespace(), dispatchedAt + RESOURCE_ACK_IDLE_MILLIS);
                    }
                }
                else if (sentOperation instanceof VisualWire.ResourceReference resource && v.pending.get(pendingKey)==original && resource.sha256().equals(v.resourceBundles.get(resource.namespace())))
                    if(!resource.sha256().equals(v.readyResourceBundles.get(resource.namespace())))v.resourceDeadlines.put(resource.namespace(), dispatchedAt + RESOURCE_ACK_IDLE_MILLIS);
                if (sentOperation instanceof VisualWire.CueEvent cue) v.cues.remove(cue.cue().id());
                else if (sentOperation instanceof VisualWire.AudioPlay) {
                    v.pending.remove(pendingKey, original);
                    v.audioDeadlines.remove(pendingKey);
                }
                else if (sentOperation instanceof VisualWire.CueBatch batch)
                    for (var cue : batch.cues()) v.cues.remove(cue.id());
                else if (sentOperation instanceof VisualWire.Lease lease)
                    for (UUID instance : lease.instances()) {if(v.pendingLeaseStamps.get(instance)==leaseStamps.get(instance)){v.pendingLeases.remove(instance,lease.timeoutMillis());v.pendingLeaseStamps.remove(instance);}}
                else v.pending.remove(pendingKey,original);v.preparedResourceFrames.remove(original);var preparedTicket=v.preparedResourceTickets.remove(original);if(preparedTicket!=null)resourcePreparation.consumed(preparedTicket);
                };
                if(v.version>=11)batchCommits.add(commit);
                else dispatchSingle(id,v,Wire.encode(new Wire.VisualData(payload)),List.of(commit));
            }
            if (!visualBatch.isEmpty()) {dispatchBatchPayload(id,v,visualBatch,batchCommits,batchCritical,()->resourceAdmissions.forEach(Runnable::run),archivePackets>0);batchCommits.clear();}
            v.snapshot = !v.pending.isEmpty() && v.snapshot;
        }
        // Refill only after all completed deliveries released their slots; rotated order prevents incumbents monopolizing the pool.
        if(resourcePreparation!=null)for(var entry:outboundOrder)prefetchResources(entry.getKey(),entry.getValue());
    }

    void closeOutboundPreparation(){thread();outboundClosed=true;if(resourcePreparation!=null)resourcePreparation.close();}

    private boolean readyInstanceAnimation(Viewer viewer, VisualWire.Operation operation) {
        if (protectedDispatch == null || viewer.explicitPreparations.isEmpty()) return false;
        Animation animation;
        if (operation instanceof VisualWire.TimedAnimate timed) animation = timed.animation();
        else if (operation instanceof VisualWire.Animate untimed) animation = untimed.animation();
        else return false;
        var sent = viewer.sentInstances.get(animation.instance());
        // A clip can pass the background catalog once its exact instance is on the client.
        return sent != null && sent == viewer.instances.get(animation.instance())
                && viewer.ready.contains(sent.asset()) && viewer.explicitPreparations.contains(sent.asset());
    }

    private static void orderInstancePut(Viewer viewer, Map<String, VisualWire.Operation> ordered,
                                         Set<UUID> published, VisualWire.Put put) {
        UUID id = put.instance().id();
        ordered.put("instance/" + id, put);
        // The first lease must travel with its instance even when a batch fills up.
        Integer timeout = viewer.pendingLeases.get(id);
        if (timeout != null && !published.contains(id))
            ordered.put("lease/first/" + id, new VisualWire.Lease(List.of(id), timeout));
    }

    private void orderDirectPreparation(Viewer viewer, Map<String, VisualWire.Operation> ordered,
                                        VisualWire.Prepare prepare) {
        var asset = assets.get(prepare.asset());
        if (asset == null) return;

        for (var mesh : references(asset)) {
            String meshKey = "mesh/" + mesh;
            var reference = viewer.pending.get(meshKey);
            if (reference != null) {
                ordered.put(meshKey, reference);
                continue;
            }
            var chunks = meshes.get(mesh);
            if (chunks == null) continue;
            for (var chunk : chunks) {
                String chunkKey = meshKey + "/" + chunk.index();
                var pending = viewer.pending.get(chunkKey);
                if (pending != null) ordered.put(chunkKey, pending);
            }
        }
        String assetKey = "asset/" + prepare.asset();
        var definition = viewer.pending.get(assetKey);
        if (definition != null) ordered.put(assetKey, definition);
        ordered.put("prepare/" + prepare.asset(), prepare);
    }

    private void discardResourceTransfer(Viewer viewer, String namespace) {
        var transfer = viewer.resourceTransfers.remove(namespace);
        if (transfer != null && resourcePreparation != null) resourcePreparation.cancelTransfer(transfer);
    }

    private int resourceWindow(Viewer viewer, ResourceTransfer transfer) {
        return resourcePreparation != null && protectedDispatch != null && viewer.resourceTransfers.size() == 1
                && transfer.chunkBytes == VisualWire.ResourceChunk.WIDE_BYTES ? WIDE_RESOURCE_WINDOW : 1;
    }

    private void queueResourceChunks(UUID id, Viewer viewer, ResourceTransfer transfer) {
        int window = resourceWindow(viewer, transfer);
        if (resourcePreparation != null) prepareResourceChunks(id, viewer, transfer, window - transfer.queued);
        while (transfer.queued < window && transfer.next < transfer.count) {
            VisualWire.ResourceChunk chunk;
            if (resourcePreparation == null) {
                chunk = VisualWire.ResourceChunk.slice(transfer.namespace, transfer.bundle.hash(),
                        transfer.next, transfer.chunkBytes, transfer.bundle.bytes());
            } else {
                var ticket = transfer.preparations.peekFirst();
                if (ticket == null) return;
                var prepared = resourcePreparation.ready(ticket, id, viewer.epoch, transfer);
                if (prepared == null) return;
                transfer.preparations.removeFirst();
                chunk = prepared.operation;
                viewer.preparedResourceFrames.put(chunk, prepared);
                viewer.preparedResourceTickets.put(chunk, ticket);
            }
            viewer.pending.put("resource/" + transfer.namespace + "/chunk/" + transfer.next, chunk);
            transfer.next++;
            transfer.queued++;
        }
    }

    private void prepareResourceChunks(UUID id, Viewer viewer, ResourceTransfer transfer, int limit) {
        // Admit immutable chunks in index order. A ready successor never overtakes a pending predecessor.
        while (transfer.preparations.size() < limit) {
            int index = transfer.next + transfer.preparations.size();
            if (index >= transfer.count) return;
            var ticket = resourcePreparation.submit(id, viewer.epoch, transfer, transfer.namespace, transfer.bundle.hash(),
                    transfer.bundle.bytes(), index, transfer.chunkBytes);
            if (ticket == null) return;
            transfer.preparations.addLast(ticket);
        }
    }

    private void prefetchResources(UUID id, Viewer viewer) {
        if (viewers.get(id) != viewer || !allowBundleBulk.test(id)) return;
        int slots = 0;
        for (var transfer : viewer.resourceTransfers.values()) {
            if (slots++ >= 2) break;
            if (transfer.queued != 0 && viewer.protectedAttempts.isEmpty()) continue;
            prepareResourceChunks(id, viewer, transfer, resourceWindow(viewer, transfer));
        }
    }

    private void dispatchBatch(UUID id,Viewer viewer,List<byte[]> frames,List<java.util.function.LongConsumer> commits){
        dispatchBatchPayload(id,viewer,frames,commits,false,()->{},false);commits.clear();
    }
    private void dispatchSingle(UUID id,Viewer viewer,byte[] bytes,List<java.util.function.LongConsumer> commits){
        dispatchSingle(id,viewer,bytes,commits,false);
    }
    private void dispatchSingle(UUID id,Viewer viewer,byte[] bytes,List<java.util.function.LongConsumer> commits,boolean critical){dispatchSingle(id,viewer,bytes,commits,critical,()->{});}
    private boolean dispatchBatchPayload(UUID id, Viewer viewer, List<byte[]> frames,
                                         List<java.util.function.LongConsumer> commits, boolean critical,
                                         Runnable admittedPreparation, boolean continuation) {
        if (protectedDispatch == null)
            return dispatchPayload(id, viewer, Wire.encode(new Wire.VisualBatch(frames)), null,
                    commits, critical, admittedPreparation, false);
        return dispatchPayload(id, viewer, null, new VisualBatchPayload(frames),
                commits, critical, admittedPreparation, continuation);
    }
    private void dispatchSingle(UUID id,Viewer viewer,byte[] bytes,List<java.util.function.LongConsumer> commits,boolean critical,Runnable admittedPreparation){
        dispatchPayload(id,viewer,bytes,null,commits,critical,admittedPreparation,false);
    }
    private boolean dispatchPayload(UUID id,Viewer viewer,byte[] bytes,VisualBatchPayload batch,List<java.util.function.LongConsumer> commits,boolean critical,Runnable admittedPreparation,boolean continuation){
        if(viewers.get(id)!=viewer||!active.test(id)||viewers.get(id)!=viewer)throw new IllegalStateException("Stale visual dispatch");
        if (protectedDispatch != null) {
            var attempts = viewer.protectedAttempts;
            if ((!continuation && !attempts.isEmpty()) || attempts.size() >= WIDE_RESOURCE_WINDOW)
                throw new IllegalStateException("Visual dispatch already pending");
            Object attempt = new Object();
            attempts.addLast(attempt);
            var retained = List.copyOf(commits);
            try {
                LongConsumer success = at -> {
                    if (viewers.get(id) != viewer) return;
                    if (attempts.peekFirst() != attempt) {
                        disconnect(id);
                        return;
                    }
                    attempts.removeFirst();
                    for (var commit : retained) commit.accept(at);
                };
                Consumer<String> failed = why -> {
                    if (viewers.get(id) == viewer && attempts.contains(attempt)) disconnect(id);
                };
                boolean accepted = batch != null ? protectedDispatch.submitVisualBatch(id, batch, success, failed, critical)
                        : critical ? protectedDispatch.submitCritical(id, bytes, success, failed)
                        : protectedDispatch.submit(id, bytes, success, failed);
                if (viewers.get(id) != viewer) return false;
                if (accepted) admittedPreparation.run();
                else attempts.removeLastOccurrence(attempt);
                return accepted;
            } catch (RuntimeException failure) {
                if (viewers.get(id) == viewer) disconnect(id);
                throw failure;
            }
        }
        long dispatchedAt=clock.getAsLong();
        if(viewers.get(id)!=viewer)throw new IllegalStateException("Stale visual dispatch after clock");
        try{transport.send(id,bytes);}catch(RuntimeException failure){if(viewers.get(id)==viewer)disconnect(id);throw failure;}
        if(viewers.get(id)!=viewer)return false;
        for(var commit:commits)commit.accept(dispatchedAt);
        return true;
    }

    private static void rememberResource(Viewer v,String namespace,ResourceProgress progress) {
        v.resourceProgress.put(namespace,progress);
        while(v.resourceProgress.size()>64) {
            String oldest=v.resourceProgress.keySet().iterator().next();v.resourceProgress.remove(oldest);v.resourceFailures.remove(oldest);v.resourceBusy.remove(oldest);v.resourceLastHash.remove(oldest);
        }
    }

    private static void beginResource(Viewer v,String namespace,String hash,ResourceProgress progress) {
        if(!hash.equals(v.resourceLastHash.get(namespace)))v.resourceFailures.remove(namespace);
        rememberResource(v,namespace,progress);v.resourceLastHash.put(namespace,hash);v.resourceBusy.remove(namespace);
    }

    @Override public Map<String,ResourceStatus> resourceStatus(UUID viewer) {
        thread();var v=viewers.get(viewer);if(v==null)return Map.of();
        var names=new LinkedHashSet<String>();names.addAll(v.resourceBundles.keySet());names.addAll(v.resourceRetries.keySet());names.addAll(v.resourceProgress.keySet());
        var result=new LinkedHashMap<String,ResourceStatus>();
        for(String ns:names) {
            if(result.size()>=64)break;
            String hash=v.resourceBundles.get(ns);var retry=v.resourceRetries.get(ns);var p=v.resourceProgress.getOrDefault(ns,new ResourceProgress(0,-1));
            int attempts=0;
            if(hash!=null)attempts=v.resourceAttempts.getOrDefault(ns+"/"+hash,0);
            else if(retry!=null)attempts=v.resourceAttempts.getOrDefault(ns+"/"+retry.hash(),0);
            else for(var a:v.resourceAttempts.entrySet())if(a.getKey().startsWith(ns+"/"))attempts=Math.max(attempts,a.getValue());
            var failure=v.resourceFailures.getOrDefault(ns,ResourceFailure.NONE);ResourceStage stage;
            if(hash!=null&&hash.equals(v.readyResourceBundles.get(ns)))stage=ResourceStage.READY;
            else if(retry!=null||v.resourceBusy.contains(ns))stage=ResourceStage.RETRY_WAIT;
            else if(hash!=null)stage=v.resourceTransfers.containsKey(ns)?(p.sent()==0?ResourceStage.QUEUED:p.total()>=0&&p.sent()>=p.total()?ResourceStage.WAITING_ACK:ResourceStage.SENDING):ResourceStage.WAITING_ACK;
            else {stage=ResourceStage.FAILED;if(failure==ResourceFailure.NONE&&attempts>=3)failure=ResourceFailure.RETRY_LIMIT;}
            result.put(ns,new ResourceStatus(stage,attempts,p.sent(),p.total(),failure));
        }
        return Map.copyOf(result);
    }

    @Override
    public Map<String, Long> diagnostics() {
        thread();
        return Map.of(
                "viewers",
                (long) viewers.size(),
                "assets",
                (long) assets.size(),
                "instances",
                viewers.values().stream().mapToLong(v -> v.instances.size()).sum(),
                "bytes",
                sentBytes,
                "frames",
                sentFrames,
                "rejected",
                rejected,
                "pending",
                viewers.values().stream().mapToLong(v -> v.pending.size()).sum(),
                "preparedAssets", viewers.values().stream().mapToLong(v -> v.preparations.size()).sum(),
                "readyAssets", viewers.values().stream().mapToLong(v -> v.ready.size()).sum(),
                "snapshots", snapshots);
    }
}
