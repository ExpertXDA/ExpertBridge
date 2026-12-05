package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Caller authenticates backend HMAC/carrier/epoch/sequence before this scoped relay. */
public final class BackendVisualRelay {
    private static final int REGISTRY_ASSETS = 1024;
    private final Visuals visuals;
    private final Map<ActionId, Asset> assets = new HashMap<>();
    private final Map<ActionId, VisualMesh.Asset> meshes = new HashMap<>();

    private record Lease(long backendGeneration, long proxyGeneration) {}

    private final Map<UUID, Map<UUID, Lease>> owned = new HashMap<>();
    private final Map<UUID, Map<UUID, Instance>> originals = new HashMap<>();
    private final Map<UUID, Long> counters = new HashMap<>();
    private final Map<UUID, String> backends = new HashMap<>();
    private final Map<UUID, Map<ActionId, ActionId>> assetNames = new HashMap<>(),
            meshNames = new HashMap<>();
    private final Map<UUID, Set<ActionId>> assetLeases = new HashMap<>(),
            meshLeases = new HashMap<>();
    private final Map<UUID, VisualMeshAssembly> assemblies = new HashMap<>();
    private static final int MAX_RESOURCE_ASSEMBLY_BYTES = 64 * 1024 * 1024;
    // One maximum-size archive per authenticated backend, with the global cap retained as a backstop.
    private static final int MAX_RESOURCE_ASSEMBLY_BYTES_PER_BACKEND = 8 * 1024 * 1024;
    private static final int MAX_RESOURCE_STREAMS_PER_BACKEND = 64;
    private record ResourceKey(String backend, String hash) {}
    private record ResourceViewer(UUID viewer, String namespace) {}
    private static final class ResourceAssembly {
        final ResourceKey key; final int count; final byte[] data;
        final Set<ResourceViewer> viewers = new HashSet<>();
        int next; boolean complete;
        ResourceAssembly(String backend, VisualWire.ResourceChunk c) {
            key = new ResourceKey(backend, c.sha256()); count = c.count(); data = new byte[c.totalBytes()];
        }
    }
    private static final class ResourceStream {
        final ResourceAssembly assembly;
        final long started; long updated;
        int next;
        ResourceStream(ResourceAssembly assembly, long now) { this.assembly = assembly; started = updated = now; }
    }
    private final Map<UUID, Map<String, ResourceStream>> resourceAssemblies = new HashMap<>();
    private final Map<ResourceKey, ResourceAssembly> sharedResourceAssemblies = new HashMap<>();
    private final Map<String, Integer> resourceAssemblyBytesByBackend = new HashMap<>();
    private final Map<String, Integer> resourceStreamsByBackend = new HashMap<>();
    private int resourceAssemblyBytes;
    private java.util.function.BiConsumer<UUID, VisualWire.ResourceReference> resourceTimeout = (viewer, resource) -> {};
    public void onResourceTimeout(java.util.function.BiConsumer<UUID, VisualWire.ResourceReference> listener) {
        resourceTimeout = Objects.requireNonNull(listener);
    }
    public void tick() {
        long now = clock.getAsLong();
        for (var viewerEntry : List.copyOf(resourceAssemblies.entrySet())) {
            UUID viewer = viewerEntry.getKey();
            for (var entry : List.copyOf(viewerEntry.getValue().entrySet())) {
                var stream = entry.getValue();
                if (now >= stream.updated && now - stream.updated <= 10_000
                        && now >= stream.started && now - stream.started <= 120_000) continue;
                // Release only this viewer: another may still be advancing the same shared archive.
                viewerEntry.getValue().remove(entry.getKey());
                if (viewerEntry.getValue().isEmpty()) resourceAssemblies.remove(viewer);
                releaseResourceStream(viewer, entry.getKey(), stream);
                if (!stream.assembly.complete)
                    resourceTimeout.accept(viewer, new VisualWire.ResourceReference(entry.getKey(), stream.assembly.key.hash()));
            }
        }
    }
    private record Prepared(VisualWire.Prepare original, ActionId scoped) {}
    private final Map<UUID, Map<ActionId, Prepared>> preparations = new HashMap<>();

    private final Map<UUID, Map<ActionId, Boolean>> readinessStates = new HashMap<>();
    public record ResourceState(VisualWire.Prepare preparation, boolean ready) {}

    /** Forward changes, including revocation after resource reload, using the backend identity. */
    public List<ResourceState> readiness(UUID viewer) {
        var values = preparations.get(viewer);
        if (values == null) return List.of();
        var states = readinessStates.computeIfAbsent(viewer, ignored -> new HashMap<>());
        var result = new ArrayList<ResourceState>();
        for (var value : values.values()) {
            boolean ready = visuals.ready(viewer, value.scoped());
            Boolean previous = states.put(value.original().asset(), ready);
            if (previous == null || previous != ready) result.add(new ResourceState(value.original(), ready));
        }
        return List.copyOf(result);
    }

    public List<VisualWire.Prepare> ready(UUID viewer) {
        return readiness(viewer).stream().filter(ResourceState::ready).map(ResourceState::preparation).toList();
    }

    private final java.util.function.LongSupplier clock;
    public BackendVisualRelay(Visuals visuals) {
        this(visuals, () -> System.nanoTime() / 1_000_000);
    }
    BackendVisualRelay(Visuals visuals, java.util.function.LongSupplier clock) {
        this.visuals = Objects.requireNonNull(visuals);
        this.clock = Objects.requireNonNull(clock);
    }

    public void clear(UUID viewer) {
        clearScene(viewer);
        var resourceStreams = resourceAssemblies.remove(viewer);
        if (resourceStreams != null) for (var entry : resourceStreams.entrySet())
            releaseResourceStream(viewer, entry.getKey(), entry.getValue());
    }

    private void clearScene(UUID viewer) {
        for (UUID id : owned.getOrDefault(viewer, Map.of()).keySet()) visuals.remove(viewer, id);
        owned.remove(viewer);
        originals.remove(viewer);
        backends.remove(viewer);
        assemblies.remove(viewer);
        preparations.remove(viewer);
        readinessStates.remove(viewer);
        assetNames.remove(viewer);
        meshNames.remove(viewer);
        assetLeases.remove(viewer);
        meshLeases.remove(viewer);
        pruneSceneResources();
    }

    private void pruneSceneResources() {
        var usedAssets = new HashSet<ActionId>();
        for (var values : assetLeases.values()) usedAssets.addAll(values);
        var unusedAssets = new HashSet<>(assets.keySet()); unusedAssets.removeAll(usedAssets);
        if (visuals instanceof ServerVisuals server) server.unregisterAssets(unusedAssets);
        else for (var id : unusedAssets) visuals.unregister(id);
        unusedAssets.forEach(assets::remove);
        var usedMeshes = new HashSet<ActionId>();
        for (var values : meshLeases.values()) usedMeshes.addAll(values);
        var unusedMeshes = new HashSet<>(meshes.keySet()); unusedMeshes.removeAll(usedMeshes);
        if (visuals instanceof ServerVisuals server) server.unregisterMeshes(unusedMeshes);
        else for (var id : unusedMeshes) visuals.unregisterMesh(id);
        unusedMeshes.forEach(meshes::remove);
    }

    public void disconnect(UUID viewer) {
        clear(viewer);
        counters.remove(viewer);
    }

    public void acceptFrame(UUID viewer, String backend, VisualWire.Frame frame) {
        if (frame.operation() instanceof VisualWire.TimedAnimate timed) {
            var clip = timed.animation();
            long elapsed = frame.sentMillis() - timed.startedMillis();
            if (elapsed < 0) throw new IllegalArgumentException("Invalid backend visual time");
            int duration = clip.frames().getLast().millis();
            int age = (int) (clip.loop() ? elapsed % duration : Math.min(elapsed, duration));
            UUID mapped = id(backend, clip.instance());
            if (backend.equals(backends.get(viewer))
                    && owned.getOrDefault(viewer, Map.of()).containsKey(mapped))
                visuals.animateAt(
                        viewer,
                        new Animation(mapped, clip.node(), clip.frames(), clip.loop()),
                        age);
        } else if (frame.operation() instanceof VisualWire.SurfaceMotion motion) {
            var source = motion.surface();
            UUID mapped = id(backend, source.instance());
            long elapsed = frame.sentMillis() - motion.startedMillis();
            if (elapsed < 0) throw new IllegalArgumentException("Invalid backend surface time");
            if (backend.equals(backends.get(viewer))
                    && owned.getOrDefault(viewer, Map.of()).containsKey(mapped))
                visuals.surfaceAt(viewer, new Surface(mapped, source.node(), source.cyclesPerSecond(),
                        source.wavelength(), source.minBrightness()), (int)(elapsed % 60_000));
        } else if (frame.operation() instanceof VisualWire.CueBatch batch) {
            for (var cue : batch.cues()) accept(viewer, backend, new VisualWire.CueEvent(cue));
        } else accept(viewer, backend, frame.operation());
    }

    public void accept(UUID viewer, String backend, VisualWire.Operation operation) {
        if (!visuals.supported(viewer)) return;
        Wire.identity(backend);
        if (!backend.equals(backends.getOrDefault(viewer, backend))) clear(viewer);
        backends.put(viewer, backend);
        long serial = counters.merge(viewer, 1L, Long::sum);
        if (serial <= 0) throw new IllegalStateException("Backend visual generation exhausted");
        if (operation instanceof VisualWire.Clear) {
            clearScene(viewer);
            return;
        }
        if (operation instanceof VisualWire.CueEvent event) {
            var cue = event.cue();
            visuals.cue(
                    viewer,
                    new Cue(
                            id(backend, cue.id()),
                            cue.cast(),
                            cue.caster(),
                            cue.dimension(),
                            cue.origin(),
                            cue.startTick(),
                            cue.seed(),
                            cue.shape(),
                            cue.rgb(),
                            cue.radius(),
                            cue.durationMillis(),
                            cue.sound(),
                            cue.volume(),
                            cue.pitch()));
            return;
        }
        if (operation instanceof VisualWire.ResourceChunk c) {
            if (visuals instanceof ServerVisuals server) server.relayedResources(viewer);
            acceptResourceChunk(viewer, backend, c);
            return;
        }
        if (operation instanceof VisualWire.ResourceReference reference) {
            if (visuals instanceof ServerVisuals server) server.relayedResources(viewer);
            if (!(visuals instanceof ServerVisuals server)
                    || !server.resourceReference(viewer, reference.namespace(), reference.sha256()))
                throw new IllegalArgumentException("Backend resource reference unavailable");
            return;
        }
        if (operation instanceof VisualWire.AudioPlay audio) {
            visuals.playAudio(viewer, audio.event(), audio.dimension(), audio.origin(), audio.volume(), audio.pitch());
            return;
        }
        if (operation instanceof VisualWire.ForgetAsset forget) {
            forgetAsset(viewer, backend, forget.asset());
            return;
        }
        if (operation instanceof VisualWire.ForgetMesh forget) {
            forgetMesh(viewer, forget.mesh());
            return;
        }
        if (operation instanceof VisualWire.MeshChunk c) {
            if (visuals.version(viewer) < 3)
                throw new IllegalArgumentException("Backend mesh capability absent");
            var mesh =
                    assemblies
                            .computeIfAbsent(viewer, k -> new VisualMeshAssembly())
                            .accept(c, System.nanoTime() / 1_000_000);
            if (mesh != null) {
                var scoped = VisualMeshAssembly.scopedMesh(mesh);
                var mapped = new VisualMesh.Asset(scoped, mesh.parts(), mesh.texture());
                if (!meshes.containsKey(scoped)) {
                    if (meshes.size() >= REGISTRY_ASSETS)
                        throw new IllegalArgumentException("Backend mesh registry budget");
                    if (!visuals.registerMesh(mapped))
                        throw new IllegalArgumentException("Backend mesh registration unavailable");
                    meshes.put(scoped, mapped);
                }
                meshNames.computeIfAbsent(viewer, k -> new HashMap<>()).put(mesh.id(), scoped);
                meshLeases.computeIfAbsent(viewer, k -> new HashSet<>()).add(scoped);
            }
            return;
        }
        if (operation instanceof VisualWire.Define p) {
            var names = meshNames.getOrDefault(viewer, Map.of());
            var parts =
                    p.asset().parts().stream()
                            .map(
                                    n ->
                                            new Part(
                                                    n.key(),
                                                    n.parent(),
                                                    n.bone(),
                                                    n.kind(),
                                                    n.transform(),
                                                    n.models().stream()
                                                            .map(
                                                                    m ->
                                                                            new Model(
                                                                                    m.item()
                                                                                                            .length()
                                                                                                    > 128
                                                                                            ? m
                                                                                                    .item()
                                                                                            : names.getOrDefault(
                                                                                                            new ActionId(
                                                                                                                    m
                                                                                                                            .item()),
                                                                                                            new ActionId(
                                                                                                                    m
                                                                                                                            .item()))
                                                                                                    .value(),
                                                                                    m.length(),
                                                                                    m.pivot(),
                                                                                    m.group(),
                                                                                    m.width()))
                                                            .toList(),
                                                    n.segments(),
                                                    n.view(),
                                                    n.inertia(),
                                                    n.sag()))
                            .toList();
            var mapped = new Asset(p.asset().id(), parts);
            var scoped = scoped(mapped.id(), "a", backend,
                    VisualWire.encode(new VisualWire.Frame(0, 0, 0, new VisualWire.Define(mapped))));
            mapped = new Asset(scoped, parts);
            if (!assets.containsKey(scoped)) {
                if (assets.size() >= REGISTRY_ASSETS)
                    throw new IllegalArgumentException("Backend asset registry budget");
                visuals.register(mapped);
                assets.put(scoped, mapped);
            }
            assetNames.computeIfAbsent(viewer, k -> new HashMap<>()).put(p.asset().id(), scoped);
            assetLeases.computeIfAbsent(viewer, k -> new HashSet<>()).add(scoped);
            return;
        }
        if (operation instanceof VisualWire.Prepare p) {
            var scoped = assetNames.getOrDefault(viewer, Map.of()).get(p.asset());
            if (scoped == null) throw new IllegalArgumentException("Missing backend prepare asset");
            if (visuals.prepare(viewer, scoped)) {
                preparations.computeIfAbsent(viewer, ignored -> new HashMap<>()).put(p.asset(), new Prepared(p, scoped));
                readinessStates.computeIfAbsent(viewer, ignored -> new HashMap<>()).remove(p.asset());
            }
            return;
        }
        if (operation instanceof VisualWire.Lease lease) {
            var viewerOwned = owned.getOrDefault(viewer, Map.of());
            var mapped = lease.instances().stream().map(source -> id(backend, source))
                    .filter(viewerOwned::containsKey).toList();
            if (!mapped.isEmpty()) visuals.lease(viewer, mapped, lease.timeoutMillis());
            return;
        }
        if (operation instanceof VisualWire.TransformUpdate delta) {
            var old = originals.getOrDefault(viewer, Map.of()).get(delta.instance());
            if (old == null || old.generation() != delta.generation()) return;
            accept(viewer, backend, new VisualWire.Put(new Instance(old.id(), old.generation(),
                    old.asset(), old.attachment(), delta.transform(), old.nodes())));
            return;
        }
        if (operation instanceof VisualWire.Nodes delta) {
            var old = originals.getOrDefault(viewer, Map.of()).get(delta.instance());
            if (old == null || old.generation() != delta.generation()) return;
            var nodes = new LinkedHashMap<String, Node>();
            for (var n : old.nodes()) nodes.put(n.key(), n);
            for (var key : delta.removes()) nodes.remove(key);
            for (var n : delta.upserts()) nodes.put(n.key(), n);
            accept(
                    viewer,
                    backend,
                    new VisualWire.Put(
                            new Instance(
                                    old.id(),
                                    old.generation(),
                                    old.asset(),
                                    old.attachment(),
                                    old.transform(),
                                    List.copyOf(nodes.values()))));
            return;
        }
        if (operation instanceof VisualWire.Put p) {
            var i = p.instance();
            UUID id = id(backend, i.id());
            var lease = owned.getOrDefault(viewer, Map.of()).get(id);
            if (lease != null && i.generation() < lease.backendGeneration()) return;
            long generation =
                    lease != null && lease.backendGeneration() == i.generation()
                            ? lease.proxyGeneration()
                            : serial;
            var nodes =
                    i.nodes().stream()
                            .map(
                                    n ->
                                            new Node(
                                                    n.key(),
                                                    n.visible(),
                                                    n.transform(),
                                                    n.model(),
                                                    n.tip(),
                                                    n.path().stream()
                                                            .map(a -> attachment(backend, a))
                                                            .toList(),
                                                    n.throughView()))
                            .toList();
            var asset =
                    assetNames.getOrDefault(viewer, Map.of()).getOrDefault(i.asset(), i.asset());
            if (visuals.put(
                    viewer,
                    new Instance(
                            id,
                            generation,
                            asset,
                            attachment(backend, i.attachment()),
                            i.transform(),
                            nodes))) {
                owned.computeIfAbsent(viewer, k -> new HashMap<>())
                        .put(id, new Lease(i.generation(), generation));
                originals.computeIfAbsent(viewer, k -> new HashMap<>()).put(i.id(), i);
            }
        } else if (operation instanceof VisualWire.Remove p) {
            UUID id = id(backend, p.instance());
            var lease = owned.getOrDefault(viewer, Map.of()).get(id);
            if (lease != null && p.generation() >= lease.backendGeneration()) {
                visuals.remove(viewer, id);
                owned.get(viewer).remove(id);
                var state = originals.get(viewer);
                if (state != null) state.remove(p.instance());
            }
        } else if (operation instanceof VisualWire.Animate p) {
            var a = p.animation();
            UUID id = id(backend, a.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.animate(viewer, new Animation(id, a.node(), a.frames(), a.loop()));
        } else if (operation instanceof VisualWire.TintState p) {
            var tint = p.tint();
            UUID id = id(backend, tint.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.tint(viewer, new Tint(id, tint.node(), tint.argb()));
        } else if (operation instanceof VisualWire.MaterialState p) {
            var material = p.material();
            UUID id = id(backend, material.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.material(viewer, new Material(id, material.node(), material.lighting(), material.brightness()));
        } else if (operation instanceof VisualWire.Present p) {
            var profile = p.presentation();
            UUID id = id(backend, profile.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.presentation(viewer, new Presentation(id, profile.firstPersonOffset(), profile.scale()));
        } else if (operation instanceof VisualWire.Mask p) {
            var m = p.mask();
            UUID id = id(backend, m.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.heldMask(
                        viewer,
                        new HeldMask(
                                id, m.item(), m.tagKey(), m.tagValue(), m.firstPersonOffset()));
        } else if (operation instanceof VisualWire.Pose p) {
            var pose = p.pose();
            UUID id = id(backend, pose.instance());
            if (owned.getOrDefault(viewer, Map.of()).containsKey(id))
                visuals.heldPose(viewer, new HeldPose(id, pose.grip(), pose.transitionMillis()));
        }
    }

    private void forgetAsset(UUID viewer, String backend, ActionId asset) {
        var names = assetNames.get(viewer);
        ActionId scoped = names == null ? null : names.remove(asset);
        if (scoped == null || names.containsValue(scoped)) return;
        assetLeases.get(viewer).remove(scoped);
        var pending = preparations.get(viewer);
        if (pending != null) pending.remove(asset);
        var ready = readinessStates.get(viewer);
        if (ready != null) ready.remove(asset);
        var states = originals.get(viewer);
        if (states != null) states.entrySet().removeIf(entry -> {
            if (!entry.getValue().asset().equals(asset)) return false;
            UUID mapped = id(backend, entry.getKey());
            owned.get(viewer).remove(mapped);
            visuals.remove(viewer, mapped);
            return true;
        });
        if (visuals instanceof ServerVisuals server) server.forgetViewerAsset(viewer, scoped);
        if (assetLeases.values().stream().noneMatch(values -> values.contains(scoped))) {
            visuals.unregister(scoped);
            assets.remove(scoped);
        }
    }

    private void forgetMesh(UUID viewer, ActionId mesh) {
        var assembly = assemblies.get(viewer);
        if (assembly != null) assembly.forget(mesh);
        var names = meshNames.get(viewer);
        ActionId scoped = names == null ? null : names.get(mesh);
        if (scoped == null) return;
        boolean used = assetLeases.getOrDefault(viewer, Set.of()).stream().map(assets::get)
                .filter(Objects::nonNull).flatMap(asset -> asset.parts().stream())
                .flatMap(part -> part.models().stream()).anyMatch(model -> model.item().equals(scoped.value()));
        if (used) throw new IllegalArgumentException("Backend retired a mesh that is still referenced");
        names.remove(mesh);
        if (names.containsValue(scoped)) return;
        meshLeases.get(viewer).remove(scoped);
        if (visuals instanceof ServerVisuals server) server.forgetViewerMesh(viewer, scoped);
        if (meshLeases.values().stream().noneMatch(values -> values.contains(scoped))) {
            visuals.unregisterMesh(scoped);
            meshes.remove(scoped);
        }
    }

    int pendingResourceBytes() { return resourceAssemblyBytes; }

    private void acceptResourceChunk(UUID viewer, String backend, VisualWire.ResourceChunk c) {
        if (visuals.version(viewer) < 13) return;
        var streams = resourceAssemblies.computeIfAbsent(viewer, ignored -> new HashMap<>());
        var stream = streams.get(c.namespace());
        if (c.index() == 0) {
            if (stream != null) {
                streams.remove(c.namespace());
                releaseResourceStream(viewer, c.namespace(), stream);
                stream = null;
            }
            if (streams.size() >= 8) {
                if (streams.isEmpty()) resourceAssemblies.remove(viewer, streams);
                throw new IllegalArgumentException("Backend resource stream limit");
            }
            if (resourceStreamsByBackend.getOrDefault(backend, 0) >= MAX_RESOURCE_STREAMS_PER_BACKEND) {
                if (streams.isEmpty()) resourceAssemblies.remove(viewer, streams);
                throw new IllegalArgumentException("Backend resource stream limit");
            }
            var key = new ResourceKey(backend, c.sha256());
            var assembly = sharedResourceAssemblies.get(key);
            if (assembly == null) {
                if (resourceAssemblyBytesByBackend.getOrDefault(backend, 0) + (long)c.totalBytes()
                                > MAX_RESOURCE_ASSEMBLY_BYTES_PER_BACKEND
                        || resourceAssemblyBytes + (long)c.totalBytes() > MAX_RESOURCE_ASSEMBLY_BYTES) {
                    if (streams.isEmpty()) resourceAssemblies.remove(viewer, streams);
                    throw new IllegalArgumentException("Backend resource assembly budget");
                }
                assembly = new ResourceAssembly(backend, c);
                sharedResourceAssemblies.put(key, assembly);
                resourceAssemblyBytes += c.totalBytes();
                resourceAssemblyBytesByBackend.merge(backend, c.totalBytes(), Integer::sum);
            }
            if (assembly.count != c.count() || assembly.data.length != c.totalBytes()) {
                if (streams.isEmpty()) resourceAssemblies.remove(viewer, streams);
                throw new IllegalArgumentException("Backend resource shape mismatch");
            }
            stream = new ResourceStream(assembly, clock.getAsLong());
            streams.put(c.namespace(), stream);
            assembly.viewers.add(new ResourceViewer(viewer, c.namespace()));
            resourceStreamsByBackend.merge(backend, 1, Integer::sum);
            if (assembly.complete && !visuals.installResourceBundle(viewer, c.namespace(), assembly.data)) {
                removeResourceStream(new ResourceViewer(viewer, c.namespace()), assembly);
                throw new IllegalArgumentException("Backend resource registration unavailable");
            }
        }
        if (stream == null || !stream.assembly.key.backend().equals(backend) || stream.next != c.index()
                || !stream.assembly.key.hash().equals(c.sha256())
                || stream.assembly.count != c.count() || stream.assembly.data.length != c.totalBytes()) {
            if (stream != null) { streams.remove(c.namespace()); releaseResourceStream(viewer, c.namespace(), stream); }
            throw new IllegalArgumentException("Backend resource chunk order");
        }
        var assembly = stream.assembly;
        stream.updated = clock.getAsLong();
        if (!assembly.complete && c.index() == assembly.next) {
            byte[] bytes = c.bytes();
            System.arraycopy(bytes, 0, assembly.data, c.index() * 16384, bytes.length);
            assembly.next++;
            if (assembly.next == assembly.count) {
                if (!VisualMeshAssembly.sha256(assembly.data).equals(assembly.key.hash())) {
                    discardResourceAssembly(assembly);
                    throw new IllegalArgumentException("Backend resource hash mismatch");
                }
                assembly.complete = true;
                boolean rejected = false;
                for (var owner : List.copyOf(assembly.viewers)) {
                    if (visuals.installResourceBundle(owner.viewer(), owner.namespace(), assembly.data)) continue;
                    if (owner.equals(new ResourceViewer(viewer, c.namespace()))) rejected = true;
                    removeResourceStream(owner, assembly);
                }
                if (rejected) throw new IllegalArgumentException("Backend resource registration unavailable");
            }
        } else if (!assembly.complete && c.index() > assembly.next) {
            throw new IllegalArgumentException("Backend resource shared chunk order");
        }
        stream.next++;
        if (stream.next == assembly.count) {
            streams.remove(c.namespace());
            releaseResourceStream(viewer, c.namespace(), stream);
            if (streams.isEmpty()) resourceAssemblies.remove(viewer);
        }
    }

    private void releaseResourceStream(UUID viewer, String namespace, ResourceStream stream) {
        var assembly = stream.assembly;
        if (!assembly.viewers.remove(new ResourceViewer(viewer, namespace))) return;
        resourceStreamsByBackend.compute(assembly.key.backend(), (ignored, count) -> count == 1 ? null : count - 1);
        if (assembly.viewers.isEmpty() && sharedResourceAssemblies.remove(assembly.key, assembly)) {
            resourceAssemblyBytes -= assembly.data.length;
            resourceAssemblyBytesByBackend.compute(assembly.key.backend(),
                    (ignored, bytes) -> bytes == assembly.data.length ? null : bytes - assembly.data.length);
        }
    }

    private void removeResourceStream(ResourceViewer owner, ResourceAssembly assembly) {
        var streams = resourceAssemblies.get(owner.viewer());
        if (streams == null) return;
        var stream = streams.get(owner.namespace());
        if (stream == null || stream.assembly != assembly) return;
        streams.remove(owner.namespace());
        if (streams.isEmpty()) resourceAssemblies.remove(owner.viewer(), streams);
        releaseResourceStream(owner.viewer(), owner.namespace(), stream);
    }

    private void discardResourceAssembly(ResourceAssembly assembly) {
        for (var owner : List.copyOf(assembly.viewers)) removeResourceStream(owner, assembly);
    }

    private static ActionId scoped(
            ActionId original, String kind, String backend, byte[] definition) {
        var digest =
                VisualMeshAssembly.sha256(
                        (backend + "/" + VisualMeshAssembly.sha256(definition))
                                .getBytes(StandardCharsets.UTF_8));
        return new ActionId(
                original.value().split(":", 2)[0] + ":" + kind + "/" + digest.substring(0, 44));
    }

    private static UUID id(String backend, UUID original) {
        return UUID.nameUUIDFromBytes(
                ("expertbridge/backend/" + backend + "/" + original)
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static Attachment attachment(String backend, Attachment a) {
        return a.target() == Target.NODE
                ? Attachment.node(a.dimension(), id(backend, a.parent()), a.node(), a.offset())
                : a;
    }
}
