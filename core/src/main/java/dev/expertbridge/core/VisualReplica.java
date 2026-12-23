package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.util.*;

/** Atomic validation before exposing any network state to a renderer. One replica per session. */
public final class VisualReplica {
    private final Map<ActionId, Asset> assets = new LinkedHashMap<>();
    private final Map<UUID, Instance> instances = new LinkedHashMap<>();
    private final Map<UUID, Long> generations = new HashMap<>();
    private final Map<UUID, Map<String, Animation>> animations = new HashMap<>();
    private final Map<UUID, HeldMask> masks = new HashMap<>();
    private final Map<UUID, HeldPose> heldPoses = new HashMap<>();
    private final Map<UUID, Presentation> presentations = new HashMap<>();
    private final Map<UUID, Map<String, Material>> materials = new HashMap<>();
    private final Map<UUID, Map<String, Tint>> tints = new HashMap<>();
    public Tint tint(UUID instance, String node) { return tints.getOrDefault(instance, Map.of()).get(node); }
    public Material material(UUID instance, String node) { return materials.getOrDefault(instance, Map.of()).get(node); }
    public Presentation presentation(UUID id) { return presentations.get(id); }
    private final Map<ActionId, VisualMesh.Asset> meshes = new LinkedHashMap<>();
    private final Map<ActionId, String> meshHashes = new HashMap<>();
    private final Map<ActionId, Integer> meshSizes = new HashMap<>();
    private java.util.function.Function<String, Optional<VisualMesh.Asset>> cacheLookup = h -> Optional.empty();
    private java.util.function.Consumer<VisualMesh.Asset> cacheStore = m -> {};
    private java.util.function.Function<ActionId, PreparedMeshAsset> preparedCatalog = id -> null;
    public void meshCache(java.util.function.Function<String, Optional<VisualMesh.Asset>> lookup,
                          java.util.function.Consumer<VisualMesh.Asset> store) {
        cacheLookup = Objects.requireNonNull(lookup); cacheStore = Objects.requireNonNull(store);
    }
    public void preparedCatalog(java.util.function.Function<ActionId, PreparedMeshAsset> lookup) {
        preparedCatalog = Objects.requireNonNull(lookup);
    }
    private final VisualMeshAssembly assembly = new VisualMeshAssembly();
    private int meshBytes;
    private int drawableParts;
    private final Map<ActionId, VisualWire.Prepare> preparations = new LinkedHashMap<>();
    private final Map<UUID, Map<String, VisualWire.SurfaceMotion>> surfaces = new HashMap<>();
    private final Map<UUID, Long> leaseDeadlines = new HashMap<>();
    private final Set<UUID> expiredInstances = new HashSet<>();
    private Animation[] timedTrackTemplates;

    private final Map<ActionId, VisualWire.Prepare> preparationView = Collections.unmodifiableMap(preparations);
    private final Map<UUID, HeldPose> heldPoseView = Collections.unmodifiableMap(heldPoses);
    private final Map<ActionId, VisualMesh.Asset> meshView = Collections.unmodifiableMap(meshes);
    private final Map<UUID, HeldMask> maskView = Collections.unmodifiableMap(masks);
    private final Map<ActionId, Asset> assetView = Collections.unmodifiableMap(assets);
    private final Map<UUID, Instance> instanceView = Collections.unmodifiableMap(instances);

    public Map<ActionId, VisualWire.Prepare> preparations() { return preparationView; }
    public VisualWire.SurfaceMotion surface(UUID id, String node) {
        return surfaces.getOrDefault(id, Map.of()).get(node);
    }

    public Map<UUID, HeldPose> heldPoses() {
        return heldPoseView;
    }

    public Map<ActionId, VisualMesh.Asset> meshes() {
        return meshView;
    }

    private void clearResources() {
        heldPoses.clear();
        presentations.clear();
        materials.clear();
        tints.clear();
        preparations.clear();
        surfaces.clear();
        leaseDeadlines.clear();
        expiredInstances.clear();
        timedTrackTemplates = null;
        meshes.clear();
        meshHashes.clear();
        meshSizes.clear();
        meshBytes = 0;
        drawableParts = 0;
        assembly.clear();
    }

    public Map<UUID, HeldMask> masks() {
        return maskView;
    }

    private long epoch, sequence = -1, lastReceived;
    private boolean synchronizedState;

    public void reset(long epoch) {
        this.epoch = epoch;
        sequence = -1;
        lastReceived = 0;
        synchronizedState = false;
        assets.clear();
        instances.clear();
        generations.clear();
        animations.clear();
        masks.clear();
        clearResources();
    }

    public Map<ActionId, Asset> assets() {
        return assetView;
    }

    public Map<UUID, Instance> instances() {
        return instanceView;
    }

    public Map<String, Animation> animations(UUID id) {
        var attached = animations.get(id);
        return attached == null ? Map.of() : Collections.unmodifiableMap(attached);
    }

    public Animation animation(UUID id, String node) {
        var attached = animations.get(id);
        return attached == null ? null : attached.get(node);
    }

    public long lastReceived() {
        return lastReceived;
    }

    public long sequence() {
        return sequence;
    }

    public boolean hasLocallyExpiredLease(VisualWire.Lease lease) {
        if (expiredInstances.isEmpty()) return false;
        for (UUID id : lease.instances())
            if (expiredInstances.contains(id)) return true;
        return false;
    }

    /** Resolves a compact timed track for pose blending before the frame is applied. */
    public VisualWire.Operation resolveTimedTrack(VisualWire.Operation operation) {
        return switch (operation) {
            case VisualWire.TimedTrackTemplate template -> template.timed();
            case VisualWire.TimedTrackReference reference -> {
                var template = timedTrackTemplates == null ? null : timedTrackTemplates[reference.slot()];
                yield template == null ? null : new VisualWire.TimedAnimate(
                        new Animation(reference.instance(), template.node(), template.frames(), template.loop()),
                        reference.startedMillis());
            }
            default -> operation;
        };
    }

    public boolean synchronizedState() {
        return synchronizedState;
    }

    private boolean checkPreparation(Asset definition, String hash) {
        var prepared = preparedCatalog.apply(definition.id());
        if (prepared != null && prepared.definition() == definition && prepared.definitionHash().equals(hash)
                && prepared.meshHash().equals(meshHashes.get(prepared.mesh().id()))) {
            return definition.parts().stream().flatMap(part -> part.models().stream())
                    .allMatch(model -> model.item().equals(prepared.mesh().id().value())
                            || model.item().length() > 128 || !meshHashes.containsKey(new ActionId(model.item())));
        }
        return hash.equals(VisualResourceHash.hash(definition, meshHashes::get));
    }

    /** Removes expired instance state, including all dependent animation/surface/held state.
     * Generations remain tombstoned until an authoritative Clear/snapshot or a newer generation. */
    public Set<UUID> expire(long now) {
        if (leaseDeadlines.isEmpty()) return Set.of();
        List<UUID> expired = null;
        for (var entry : leaseDeadlines.entrySet()) {
            if (entry.getValue() > now) continue;
            if (expired == null) expired = new ArrayList<>();
            expired.add(entry.getKey());
        }
        if (expired == null) return Set.of();
        var removed = new LinkedHashSet<UUID>();
        for (var id : expired) expireInstance(id, removed);
        return Set.copyOf(removed);
    }

    private void expireInstance(UUID id, Set<UUID> removed) {
        if (!instances.containsKey(id) || !removed.add(id)) return;
        var expired = instances.remove(id);
        drawableParts -= VisualBudgets.parts(assets.get(expired.asset()));
        leaseDeadlines.remove(id);
        animations.remove(id);
        surfaces.remove(id);
        materials.remove(id);
        tints.remove(id);
        presentations.remove(id);
        masks.remove(id);
        heldPoses.remove(id);
        expiredInstances.add(id);
        for (var child : List.copyOf(instances.values())) {
            boolean depends = child.attachment().target() == Target.NODE
                    && id.equals(child.attachment().parent())
                    || child.nodes().stream().flatMap(node -> node.path().stream())
                            .anyMatch(a -> a.target() == Target.NODE && id.equals(a.parent()));
            if (depends) expireInstance(child.id(), removed);
        }
    }

    /** False requests a new authoritative snapshot. Stale epochs/duplicates are harmless. */
    public boolean accept(VisualWire.Frame frame, long now) {
        if (frame.epoch() != epoch || frame.sequence() <= sequence) return true;
        if (frame.operation() instanceof VisualWire.Clear) {
            assets.clear();
            instances.clear();
            generations.clear();
            animations.clear();
            masks.clear();
            clearResources();
            sequence = frame.sequence();
            lastReceived = now;
            synchronizedState = true;
            return true;
        }
        if (!synchronizedState || frame.sequence() != sequence + 1) return invalidate();
        expire(now);
        assembly.expire(now);
        var operation = resolveTimedTrack(frame.operation());
        if (operation == null) return invalidate();
        if (frame.operation() instanceof VisualWire.TimedTrackTemplate template) {
            if (timedTrackTemplates == null)
                timedTrackTemplates = new Animation[VisualWire.TIMED_TRACK_TEMPLATE_LIMIT];
            if (timedTrackTemplates[template.slot()] != null || template.timed().startedMillis() > frame.sentMillis())
                return invalidate();
            // Later instances can share this curve even if the first instance expired locally.
            timedTrackTemplates[template.slot()] = template.timed().animation();
        }
        UUID dependent = switch (operation) {
            case VisualWire.TintState p -> p.tint().instance();
            case VisualWire.MaterialState p -> p.material().instance();
            case VisualWire.Present p -> p.presentation().instance();
            case VisualWire.Nodes p -> p.instance();
            case VisualWire.Animate p -> p.animation().instance();
            case VisualWire.TimedAnimate p -> p.animation().instance();
            case VisualWire.SurfaceMotion p -> p.surface().instance();
            case VisualWire.Mask p -> p.mask().instance();
            case VisualWire.Pose p -> p.pose().instance();
            case VisualWire.TransformUpdate p -> p.instance();
            default -> null;
        };
        if (dependent != null && expiredInstances.contains(dependent)
                && !instances.containsKey(dependent)) {
            sequence = frame.sequence();
            lastReceived = now;
            return true;
        }
        if (operation instanceof VisualWire.TransformUpdate delta) {
            var old = instances.get(delta.instance());
            if (old == null || delta.generation() > old.generation()) return invalidate();
            if (delta.generation() < old.generation()) {
                sequence = frame.sequence(); lastReceived = now; return true;
            }
            operation = new VisualWire.Put(new Instance(old.id(), old.generation(), old.asset(),
                    old.attachment(), delta.transform(), old.nodes()));
        }
        if (operation instanceof VisualWire.Nodes delta) {
            var old = instances.get(delta.instance());
            if (old == null || delta.generation() > old.generation()) return invalidate();
            if (delta.generation() < old.generation()) {
                sequence = frame.sequence();
                lastReceived = now;
                return true;
            }
            var nodes = new LinkedHashMap<String, Node>();
            for (var n : old.nodes()) nodes.put(n.key(), n);
            for (String key : delta.removes()) nodes.remove(key);
            for (var n : delta.upserts()) nodes.put(n.key(), n);
            operation =
                    new VisualWire.Put(
                            new Instance(
                                    old.id(),
                                    old.generation(),
                                    old.asset(),
                                    old.attachment(),
                                    old.transform(),
                                    List.copyOf(nodes.values())));
        }
        if (operation instanceof VisualWire.Lease lease) {
            // A late renewal is harmless and cannot revive its expired generation.
            for (UUID id : lease.instances())
                if (instances.containsKey(id)) leaseDeadlines.put(id, now + lease.timeoutMillis());
        } else if (operation instanceof VisualWire.MeshReference ref) {
            var cached = cacheLookup.apply(ref.sha256());
            if (cached.isEmpty() || !cached.get().id().equals(ref.id())) return invalidate();
            var encoded = VisualMeshCodec.encode(cached.get());
            if (!VisualMeshAssembly.sha256(encoded).equals(ref.sha256())) return invalidate();
            var previous = meshes.get(ref.id());
            if (previous != null && !previous.equals(cached.get())) return invalidate();
            if (previous == null) {
                if (meshes.size() >= VisualMeshAssembly.MAX_ASSETS || meshBytes + encoded.length > VisualMeshAssembly.MAX_RESIDENT_BYTES) return invalidate();
                meshes.put(ref.id(), cached.get());
                meshHashes.put(ref.id(), ref.sha256());
                meshSizes.put(ref.id(), encoded.length);
                meshBytes += encoded.length;
            }
        } else if (operation instanceof VisualWire.MeshChunk c) {
            try {
                var completed = assembly.accept(c, now);
                if (completed != null) {
                    var previous = meshes.get(completed.id());
                    if (previous != null && !previous.equals(completed)) return invalidate();
                    if (previous == null) {
                        int size = VisualMeshCodec.encode(completed).length;
                        if (meshes.size() >= VisualMeshAssembly.MAX_ASSETS
                                || meshBytes + size > VisualMeshAssembly.MAX_RESIDENT_BYTES)
                            return invalidate();
                        meshes.put(completed.id(), completed);
                        meshHashes.put(completed.id(), c.sha256());
                        meshSizes.put(completed.id(), size);
                        meshBytes += size;
                        cacheStore.accept(completed);
                    }
                }
            } catch (IllegalArgumentException e) {
                return invalidate();
            }
        } else if (operation instanceof VisualWire.TintState p) {
            var tint = p.tint();
            var instance = instances.get(tint.instance());
            if (instance == null || assets.get(instance.asset()).parts().stream()
                    .noneMatch(part -> part.key().equals(tint.node()) && part.kind() == Kind.MODEL
                            && part.models().stream().allMatch(model -> model.item().length() <= 128
                            && meshes.containsKey(new ActionId(model.item()))))) return invalidate();
            tints.computeIfAbsent(instance.id(), ignored -> new HashMap<>()).put(tint.node(), tint);
        } else if (operation instanceof VisualWire.MaterialState p) {
            var material = p.material();
            var instance = instances.get(material.instance());
            if (instance == null || assets.get(instance.asset()).parts().stream()
                    .noneMatch(part -> part.key().equals(material.node()) && part.kind() == Kind.MODEL
                            && part.models().stream().allMatch(model -> model.item().length() <= 128
                            && meshes.containsKey(new ActionId(model.item()))))) return invalidate();
            materials.computeIfAbsent(instance.id(), ignored -> new HashMap<>()).put(material.node(), material);
        } else if (operation instanceof VisualWire.Present p) {
            var instance = instances.get(p.presentation().instance());
            if (instance == null || instance.attachment().target() != Target.ENTITY) return invalidate();
            presentations.put(instance.id(), p.presentation());
        } else if (operation instanceof VisualWire.Prepare p) {
            var definition = assets.get(p.asset());
            if (definition == null || !checkPreparation(definition, p.hash()))
                return invalidate();
            preparations.put(p.asset(), p);
        } else if (operation instanceof VisualWire.Unprepare p) {
            preparations.computeIfPresent(p.asset(), (asset, request) -> request.request() == p.request() ? null : request);
        } else if (operation instanceof VisualWire.ForgetAsset p) {
            var removed = new HashSet<UUID>();
            for (var instance : List.copyOf(instances.values()))
                if (instance.asset().equals(p.asset())) expireInstance(instance.id(), removed);
            preparations.remove(p.asset());
            assets.remove(p.asset());
        } else if (operation instanceof VisualWire.ForgetMesh p) {
            boolean referenced = assets.values().stream().flatMap(asset -> asset.parts().stream())
                    .flatMap(part -> part.models().stream()).anyMatch(model -> model.item().equals(p.mesh().value()));
            if (referenced) return invalidate();
            assembly.forget(p.mesh());
            meshes.remove(p.mesh());
            meshHashes.remove(p.mesh());
            Integer bytes = meshSizes.remove(p.mesh());
            if (bytes != null) meshBytes -= bytes;
        } else if (operation instanceof VisualWire.SurfaceMotion p) {
            var instance = instances.get(p.surface().instance());
            if (instance == null || p.startedMillis() > frame.sentMillis()
                    || assets.get(instance.asset()).parts().stream().noneMatch(part -> part.key().equals(p.surface().node())))
                return invalidate();
            surfaces.computeIfAbsent(instance.id(), ignored -> new HashMap<>()).put(p.surface().node(), p);
        } else if (operation instanceof VisualWire.Pose p) {
            if (!masks.containsKey(p.pose().instance())) return invalidate();
            heldPoses.put(p.pose().instance(), p.pose());
        } else if (operation instanceof VisualWire.Mask p) {
            var instance = instances.get(p.mask().instance());
            if (instance == null
                    || instance.attachment().target() != Target.ENTITY
                    || !p.mask()
                            .tagKey()
                            .startsWith(instance.asset().value().split(":", 2)[0] + ":"))
                return invalidate();
            masks.put(p.mask().instance(), p.mask());
        } else if (operation instanceof VisualWire.Define p) {
            if (!assets.containsKey(p.asset().id()) && assets.size() >= VisualMeshAssembly.MAX_ASSETS) return invalidate();
            // An asset definition is immutable within a snapshot. Explicit unregister/resnapshot
            // prevents existing instances silently changing shape under the renderer.
            var old = assets.get(p.asset().id());
            if (old != null && !old.equals(p.asset())) return invalidate();
            var prepared = preparedCatalog.apply(p.asset().id());
            assets.put(p.asset().id(), prepared != null && prepared.definition().equals(p.asset())
                    ? prepared.definition() : p.asset());
        } else if (operation instanceof VisualWire.Put p) {
            var value = p.instance();
            var asset = assets.get(value.asset());
            if (asset == null) return invalidate();
            long generation = generations.getOrDefault(value.id(), 0L);
            if (value.generation() < generation
                    || value.generation() == generation && !instances.containsKey(value.id())) {
                sequence = frame.sequence();
                lastReceived = now;
                return true;
            }
            if (!instances.containsKey(value.id()) && instances.size() >= Visuals.MAX_INSTANCES) return invalidate();
            var existing = instances.get(value.id());
            int nextParts = drawableParts + VisualBudgets.parts(asset)
                    - (existing == null ? 0 : VisualBudgets.parts(assets.get(existing.asset())));
            if(nextParts>VisualBudgets.V9_PARTS)return invalidate();
            var nodeKeys = new HashSet<String>();
            for (var part : asset.parts()) nodeKeys.add(part.key());
            for (var node : value.nodes()) {
                if (!nodeKeys.contains(node.key())) return invalidate();
                var part =
                        asset.parts().stream()
                                .filter(a -> a.key().equals(node.key()))
                                .findFirst()
                                .orElseThrow();
                if (node.model() >= part.models().size() || node.tip() >= part.models().size())
                    return invalidate();
            }
            if (!attachmentValid(value.attachment(), value.id())) return invalidate();
            for (var node : value.nodes())
                for (var attachment : node.path())
                    if (!attachmentValid(attachment, value.id())) return invalidate();
            var previous = instances.get(value.id());
            if (previous == null
                    || value.generation() > generation
                    || !previous.asset().equals(value.asset())
                    || !previous.attachment().sameSource(value.attachment())) {
                materials.remove(value.id());
                tints.remove(value.id());
                presentations.remove(value.id());
                masks.remove(value.id());
                heldPoses.remove(value.id());
            }
            if (value.generation() > generation) {
                animations.remove(value.id());
                surfaces.remove(value.id());
                leaseDeadlines.remove(value.id());
                expiredInstances.remove(value.id());
            }
            instances.put(value.id(), value);
            drawableParts = nextParts;
            generations.put(value.id(), value.generation());
        } else if (operation instanceof VisualWire.Remove p) {
            if (p.generation() < 1) return invalidate();
            if (p.generation() >= generations.getOrDefault(p.instance(), 0L)) {
                var removed = instances.remove(p.instance());
                if (removed != null) drawableParts -= VisualBudgets.parts(assets.get(removed.asset()));
                animations.remove(p.instance());
                surfaces.remove(p.instance());
                materials.remove(p.instance());
                tints.remove(p.instance());
                presentations.remove(p.instance());
                masks.remove(p.instance());
                heldPoses.remove(p.instance());
                leaseDeadlines.remove(p.instance());
                expiredInstances.remove(p.instance());
                generations.put(p.instance(), p.generation());
            }
            if (generations.size() > 512) return invalidate();
        } else if (operation instanceof VisualWire.Animate p) {
            if (!animation(p.animation())) return invalidate();
        } else if (operation instanceof VisualWire.TimedAnimate p) {
            if (p.startedMillis() > frame.sentMillis() || !animation(p.animation()))
                return invalidate();
        }
        sequence = frame.sequence();
        lastReceived = now;
        return true;
    }

    private boolean animation(Animation animation) {
        var instance = instances.get(animation.instance());
        if (instance == null
                || assets.get(instance.asset()).parts().stream()
                        .noneMatch(n -> n.key().equals(animation.node()))) return false;
        animations
                .computeIfAbsent(instance.id(), id -> new HashMap<>())
                .put(animation.node(), animation);
        return true;
    }

    private boolean attachmentValid(Attachment attachment, UUID own) {
        if (attachment.target() != Target.NODE) return true;
        UUID id = attachment.parent();
        var seen = new HashSet<UUID>();
        seen.add(own);
        for (int depth = 0; depth < 8; depth++) {
            if (!seen.add(id)) return false;
            var parent = instances.get(id);
            if (parent == null) return false;
            if (depth == 0
                    && assets.get(parent.asset()).parts().stream()
                            .noneMatch(n -> n.key().equals(attachment.node()))) return false;
            if (parent.attachment().target() != Target.NODE) return true;
            id = parent.attachment().parent();
        }
        return false;
    }

    private boolean invalidate() {
        synchronizedState = false;
        instances.clear();
        animations.clear();
        masks.clear();
        clearResources();
        return false;
    }
}
