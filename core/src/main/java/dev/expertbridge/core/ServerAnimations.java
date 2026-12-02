package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.AnimationCapacityException;
import static dev.expertbridge.api.AnimationCapacityException.Resource.*;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.core.AnimationWire.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;

public final class ServerAnimations implements Animations {
    public static final int TTL = 750;
    public static final int PLAYBACK_LEASE = 3500;
    private static final int LIFECYCLE_LIMIT = 4096;
    private static final int TARGET_LIMIT = 128;
    private static final int LAYER_LIMIT = 8;
    private static final int SCENE_READY_TIMEOUT = 5000;
    private static final int STOP_RETRIES_PER_TICK = 40;
    private static final int STOP_RETRY_INTERVAL = 250;
    private static final long ASSET_BUDGET = 32L * 1024 * 1024;
    private static final boolean LAB = Boolean.getBoolean("expertbridge.lab");

    public record Tracked(Kind kind, TargetProvider provider) {}

    public record TargetDetails(
            UUID id,
            long generation,
            Kind kind,
            ActionId rig,
            String provider,
            int viewers,
            int layers) {}

    public record SessionDetails(
            UUID id,
            UUID target,
            String owner,
            String layer,
            String source,
            String clock,
            double phaseMs,
            int viewers) {}

    public record AssetDetails(
            ActionId id, ActionId rig, int tracks, int keys, int bytes, String sha256) {}

    private static final class Delivery {
        final Binding binding;final UUID session;int reservedCost;boolean typed;
        Work acceptedWork=new Work(0,0,false);
        Delivery(Binding binding,UUID session){this.binding=binding;this.session=session;}
    }

    private record Notice(long number, Lifecycle event) {}

    private static final class Observer {
        final long subscribedAfter;
        final Consumer<Lifecycle> listener;

        Observer(long subscribedAfter, Consumer<Lifecycle> listener) {
            this.subscribedAfter = subscribedAfter;
            this.listener = listener;
        }
    }

    private final Thread thread = Thread.currentThread();
    private final LongSupplier clock;
    private final Function<UUID, Tracked> tracker;
    private final Predicate<String> enabledOwner;
    private final Consumer<RuntimeException> errors;
    private final Map<String, Owned> owners = new HashMap<>();
    // Only the owner writes targets. Platform workers can look up an exact generation to retire.
    private final Map<UUID, ActorTarget> targets = new ConcurrentHashMap<>();
    private final Set<ActorTarget> pendingInvalidations = ConcurrentHashMap.newKeySet();
    private final AnimationDelivery network;
    private final Set<RunningScene> scenes = new LinkedHashSet<>();
    private final Set<UUID> liveViewers = new HashSet<>();
    private final Set<UUID> tickViewers = new HashSet<>();
    private long tickTime;
    private long generation;
    private int clipCount;
    private long assetBytes;
    private long decodedAssetBytes;
    private long rejectedViewerDeliveries;
    private final Set<AnimationAsset> retiredAssets = Collections.newSetFromMap(new IdentityHashMap<>());
    private final long[] tickSamples = LAB ? new long[512] : null;
    private int tickSampleIndex, tickSampleCount;

    public ServerAnimations(
            LongSupplier clock,
            BiConsumer<UUID, byte[]> send,
            Function<UUID, Tracked> tracker,
            Predicate<String> enabledOwner,
            Consumer<RuntimeException> errors) {
        this.clock = clock;
        this.network = new AnimationDelivery(clock, send, errors);
        this.tracker = tracker;
        this.enabledOwner = enabledOwner;
        this.errors = errors;
    }

    public void configureProtectedDispatch(ProtectedDispatch value){check();network.configureDispatch(value);}

    @FunctionalInterface public interface AvatarAdmission {boolean accepts(String owner,UUID actor,UUID viewer);}
    private AvatarAdmission avatarAdmission=(owner,actor,viewer)->false;
    public void avatarAdmission(AvatarAdmission value){check();avatarAdmission=Objects.requireNonNull(value);}

    @Override
    public Owner owner(String pluginName) {
        check();
        String key = pluginName.toLowerCase(Locale.ROOT);
        if (network.closed()
                || !key.matches("[a-z0-9_.-]{1,64}")
                || !enabledOwner.test(key)
                || owners.containsKey(key))
            throw new IllegalArgumentException("Unavailable animation owner: " + pluginName);
        var owner = new Owned(key);
        owners.put(key, owner);
        return owner;
    }

    /** Current owned PLAYER playback delivered to that same actor; used by leased local control. */
    public boolean ownsControl(UUID viewer, ActionId owner, dev.expertbridge.api.ActorControl.Reference reference) {
        check();String namespace=owner.value().substring(0,owner.value().indexOf(':'));
        Owned owned=owners.get(namespace);if(owned==null||owned.closed)return false;
        for(Running running:owned.sessions) {
            if(!running.active||!running.id.equals(reference.animationSession())||!running.target.id.equals(reference.target())||running.target.generation!=reference.generation()||running.target.kind!=Kind.PLAYER||running.target.closed)continue;
            Delivery delivered=running.deliveries.get(viewer);
            return delivered!=null&&viewer.equals(delivered.binding.entityUuid());
        }
        return false;
    }

    /** Read-only playback ownership for a viewer observing this exact delivered actor. */
    public boolean ownsTimeline(UUID viewer,ActionId owner,UUID actor,dev.expertbridge.api.ActorControl.Reference reference){
        check();String namespace=owner.value().substring(0,owner.value().indexOf(':'));Owned owned=owners.get(namespace);
        if(owned==null||owned.closed)return false;
        for(Running r:owned.sessions){if(!r.active||!r.id.equals(reference.animationSession())||!r.target.id.equals(reference.target())||r.target.generation!=reference.generation()||r.target.kind!=Kind.PLAYER||r.target.closed)continue;Delivery d=r.deliveries.get(viewer);return d!=null&&actor.equals(d.binding.entityUuid());}return false;
    }

    /** Exact delivered stream identity, independent of visual binding readiness. */
    public boolean ownsAvatarStream(UUID viewer,ActionId owner,UUID actor,dev.expertbridge.api.ActorControl.Reference reference){
        check();String namespace=owner.value().substring(0,owner.value().indexOf(':'));Owned owned=owners.get(namespace);
        if(owned==null||owned.closed)return false;
        for(Running r:owned.sessions){if(!(r instanceof Streaming stream)||!r.active||!r.id.equals(reference.animationSession())||!r.target.id.equals(reference.target())||r.target.generation!=reference.generation()||r.target.kind!=Kind.PLAYER||r.target.closed)continue;
            Delivery d=r.deliveries.get(viewer);return d!=null&&actor.equals(d.binding.entityUuid())&&stream.scalarSession&&stream.revision>0&&stream.rig.equals(dev.expertbridge.api.AvatarRigSchema.rig());}
        return false;
    }
    public boolean ownsStream(UUID viewer,ActionId owner,UUID actor,dev.expertbridge.api.ActorControl.Reference reference){
        check();String namespace=owner.value().substring(0,owner.value().indexOf(':'));Owned owned=owners.get(namespace);
        if(owned==null||owned.closed)return false;
        for(Running r:owned.sessions){if(!(r instanceof Streaming)||!r.active||!r.id.equals(reference.animationSession())||!r.target.id.equals(reference.target())||r.target.generation!=reference.generation()||r.target.kind!=Kind.PLAYER||r.target.closed)continue;Delivery d=r.deliveries.get(viewer);return d!=null&&actor.equals(d.binding.entityUuid());}
        return false;
    }

    /** Callback-free association check; namespace ownership follows ownsTimeline, not ActionId equality. */
    public boolean ownsRelativePair(UUID viewer,ActionId owner,UUID leader,UUID follower,dev.expertbridge.api.RelativePresentationSources sources){
        check();if(viewer==null||owner==null||sources==null||leader==null||follower==null||leader.equals(follower))return false;
        if(!ownsTimeline(viewer,owner,leader,sources.leader())||!ownsTimeline(viewer,owner,follower,sources.follower()))return false;
        String namespace=owner.value().substring(0,owner.value().indexOf(':'));Owned owned=owners.get(namespace);
        if(owned==null||owned.closed)return false;
        for(RunningScene scene:scenes){
            if(!scene.id.equals(sources.animationScene())||scene.state!=SceneState.RUNNING)continue;
            Running a=null,b=null;
            for(Running r:scene.members){
                if(!r.active||r.owner!=owned||r.scene!=scene||r.target.closed||r.target.kind!=Kind.PLAYER||!owned.sessions.contains(r))continue;
                if(relativeMember(r,viewer,leader,sources.leader()))a=r;
                if(relativeMember(r,viewer,follower,sources.follower()))b=r;
            }
            return a!=null&&b!=null&&a!=b;
        }return false;
    }
    private boolean relativeMember(Running r,UUID viewer,UUID actor,dev.expertbridge.api.ActorControl.Reference ref){
        if(!r.id.equals(ref.animationSession())||!r.target.id.equals(ref.target())||r.target.generation!=ref.generation())return false;
        Delivery d=r.deliveries.get(viewer);return d!=null&&actor.equals(d.binding.entityUuid());
    }
    private record Work(int base,int targets,boolean typed){int cost(boolean typedMode){return base+(typedMode?BINARY32_COMPOSITION_OPS*targets:0);}}
    private Work work(Running session){
        if(session instanceof PlaybackSession p){Clip clip=p.asset.clip;return new Work(clip.scalarOperations(),clip.scalarTracks().size()+(clip.scalarProgram()==null?0:clip.scalarProgram().outputs().size()),clip.requiresBinary32Data());}
        Streaming stream=(Streaming)session;
        return new Work(2*BINARY32_STREAM_ENDPOINT_OPS*stream.peakBinary32Targets,stream.peakScalarTargets,stream.binary32Session);
    }
    private int deliveryCost(Delivery delivery){return Math.max(delivery.reservedCost,delivery.acceptedWork.base);}
    /** A prospective stream upgrade is not work on an incompatible peer. It can still own the
     * last accepted snapshot until its exact Stop succeeds; keep that shape separately. */
    private boolean supportsWork(Running running,UUID viewer,Work candidate){return running.supports(viewer)&&(!candidate.typed||network.capabilities(viewer).contains(Capability.BINARY32_DATA));}
    private Work prospectiveWork(Running running,UUID viewer,Work candidate){
        if(supportsWork(running,viewer,candidate))return candidate;
        Delivery delivery=running.deliveries.get(viewer);
        return delivery==null?new Work(0,0,false):delivery.acceptedWork;
    }
    private void acceptedWork(Running running,UUID viewer,Delivery delivery){
        acceptedWork(viewer,delivery,work(running));
    }
    private void acceptedWork(UUID viewer,Delivery delivery,Work next){
        Work prior=delivery.acceptedWork;
        delivery.acceptedWork=new Work(Math.max(prior.base,next.base),Math.max(prior.targets,next.targets),prior.typed||next.typed);
        delivery.typed=delivery.acceptedWork.typed;
        retainReservations(viewer);
    }
    private List<Running> delivered(UUID viewer){var result=new ArrayList<Running>();for(Owned owner:owners.values())for(Running running:owner.sessions)if(running.deliveries.containsKey(viewer))result.add(running);return result;}
    private void retainReservations(UUID viewer){
        var active=delivered(viewer);boolean typed=typedReserved(viewer,clock.getAsLong())||active.stream().anyMatch(running->running.deliveries.get(viewer).acceptedWork.typed);
        for(Running running:active){Delivery delivery=running.deliveries.get(viewer);delivery.reservedCost=Math.max(delivery.reservedCost,delivery.acceptedWork.cost(typed));}
    }
    // The scalar program is evaluated on each client, never by this server tick. Reserve
    // work per viewer (across all owners/actors), not across unrelated client processes.
    private record RetiringWork(int cost, long until,boolean typed,Work work) {}
    private final Map<UUID, List<RetiringWork>> retiringWork = new HashMap<>();

    private static final class PendingStop {
        final UUID viewer;
        final Stop message;
        final int cost;
        final boolean typed;
        final Work work;
        long retryAt;
        boolean dispatching;
        PendingStop(UUID viewer, Stop message, int cost,boolean typed,Work work) {
            this.viewer = viewer; this.message = message; this.cost = cost;this.typed=typed;this.work=work;
        }
    }
    // Independent of owner/session lifetime: a failed Stop can outlive both. While any exact
    // stop is pending, no new delivery starts for that viewer, bounding the queue by the
    // previously delivered sessions and preventing stale-binding/session resurrection.
    private final Map<UUID, Map<UUID, PendingStop>> pendingStops = new HashMap<>();
    private final ArrayDeque<PendingStop> stopRetries = new ArrayDeque<>();
    private long stopRetryAttempts;

    private boolean stopsPending(UUID viewer) { return pendingStops.containsKey(viewer); }

    private void stopDelivery(UUID viewer, Delivery delivery, int fade, int cost,Work work) {
        if (network.closed() || !network.hasViewer(viewer)) return;
        var stops = pendingStops.computeIfAbsent(viewer, ignored -> new LinkedHashMap<>());
        var pending = new PendingStop(viewer, new Stop(delivery.session, fade), cost,delivery.typed,work);
        if (stops.putIfAbsent(delivery.session, pending) != null) return;
        if (!tryStop(pending)) stopRetries.addLast(pending);
    }

    private boolean tryStop(PendingStop pending) {
        if(pending.dispatching)return true;
        Map<UUID,PendingStop> current=pendingStops.get(pending.viewer);
        if(current==null||current.get(pending.message.session())!=pending)return true;
        pending.dispatching=true;
        try {
            boolean admitted=network.submit(pending.viewer,pending.message,at->{
                pending.dispatching=false;
                Map<UUID,PendingStop> stops=pendingStops.get(pending.viewer);
                if(stops==null||stops.get(pending.message.session())!=pending)return;
                stops.remove(pending.message.session());if(stops.isEmpty())pendingStops.remove(pending.viewer);
                // Actual dispatch timestamp, never queue admission time.
                if(pending.message.fadeMs()>0&&(pending.cost>0||pending.work.targets>0||pending.typed))
                    retiringWork.computeIfAbsent(pending.viewer,ignored->new ArrayList<>())
                        .add(new RetiringWork(pending.cost,at+pending.message.fadeMs(),pending.typed,pending.work));
            },why->{
                // An admitted protected failure retires its crypto session. Never resend this
                // sealed Stop. Keep its reservation blocked until exact disconnect clears it.
                pending.dispatching=true;
            });
            if(admitted)return true;
        }catch(RuntimeException reportingFailure){/* Keep exact pending stop/reservation. */}
        pending.dispatching=false;pending.retryAt=clock.getAsLong()+STOP_RETRY_INTERVAL;return false;
    }

    private void retryStops(long now) {
        int remaining = Math.min(STOP_RETRIES_PER_TICK, stopRetries.size());
        while (remaining-- > 0) {
            PendingStop pending = stopRetries.removeFirst();
            if (now < pending.retryAt) { stopRetries.addLast(pending); continue; }
            stopRetryAttempts++;
            if (!tryStop(pending)) stopRetries.addLast(pending);
        }
    }

    private void clearStops(UUID viewer) {
        pendingStops.remove(viewer);
        stopRetries.removeIf(pending -> pending.viewer.equals(viewer));
    }

    private int reservedExpressionCost(UUID viewer, long now,boolean typedMode) {
        int total = retiringExpressionCost(viewer, now,typedMode);
        for (PendingStop stop : pendingStops.getOrDefault(viewer, Map.of()).values()) total += Math.max(stop.cost,stop.work.cost(typedMode));
        return total;
    }

    private int retiringExpressionCost(UUID viewer,long now){return retiringExpressionCost(viewer,now,false);}
    private int retiringExpressionCost(UUID viewer, long now,boolean typedMode) {
        List<RetiringWork> retiring = retiringWork.get(viewer);
        if (retiring == null) return 0;
        retiring.removeIf(work -> now >= work.until);
        if (retiring.isEmpty()) { retiringWork.remove(viewer); return 0; }
        return retiring.stream().mapToInt(work->Math.max(work.cost,work.work.cost(typedMode))).sum();
    }

    private boolean typedReserved(UUID viewer,long now){
        retiringExpressionCost(viewer,now);
        return retiringWork.getOrDefault(viewer,List.of()).stream().anyMatch(RetiringWork::typed)||pendingStops.getOrDefault(viewer,Map.of()).values().stream().anyMatch(stop->stop.typed);
    }
    private int deliveredExpressionCost(UUID viewer,long now){
        var active=delivered(viewer);boolean typed=typedReserved(viewer,now)||active.stream().anyMatch(running->running.deliveries.get(viewer).acceptedWork.typed);
        int total=reservedExpressionCost(viewer,now,typed);
        for(Running running:active){Delivery delivery=running.deliveries.get(viewer);total+=Math.max(delivery.reservedCost,delivery.acceptedWork.cost(typed));}
        return total;
    }
    private boolean fitsViewer(UUID viewer,Collection<Running> additions,long now){
        var active=new LinkedHashSet<>(delivered(viewer));active.addAll(additions);
        boolean typed=typedReserved(viewer,now)||active.stream().anyMatch(running->prospectiveWork(running,viewer,work(running)).typed);
        long total=reservedExpressionCost(viewer,now,typed);
        for(Running running:active){Delivery delivery=running.deliveries.get(viewer);total+=Math.max(delivery==null?0:delivery.reservedCost,prospectiveWork(running,viewer,work(running)).cost(typed));}
        return total<=MAX_ACTIVE_SCALAR_OPS;
    }
    /** Reserve all owners on each affected viewer, including ordinary contributors to raw layers. */
    private void checkExpressionAdmission(Collection<Running> additions){checkExpressionAdmission(additions,Map.of());}
    private void checkExpressionAdmission(Collection<Running> additions,Map<Running,Work> overrides){
        var all=new LinkedHashSet<Running>();for(Owned owner:owners.values())all.addAll(owner.sessions);all.addAll(additions);
        var perViewer=new HashMap<UUID,List<Running>>();var affected=new HashSet<UUID>();
        var bindings=new IdentityHashMap<ActorTarget,Map<UUID,Binding>>();
        for(Running running:all){
            Work candidate=overrides.getOrDefault(running,work(running));
            if(candidate.base==0&&candidate.targets==0&&!candidate.typed)continue;
            Set<UUID> viewers=new HashSet<>(running.deliveries.keySet());
            try{
                for(var entry:bindings.computeIfAbsent(running.target,target->Map.copyOf(target.provider.viewers())).entrySet())
                    if(running.audience.test(entry.getKey())&&running.avatarAllowed(entry.getKey(),entry.getValue())&&running.bindingSupported(entry.getValue())&&supportsWork(running,entry.getKey(),candidate))viewers.add(entry.getKey());
            }catch(RuntimeException unavailable){if(additions.contains(running))throw unavailable;}
            if(running.scene!=null&&running.scene.state==SceneState.PREPARING)viewers.addAll(running.scene.required);
            if(additions.contains(running))affected.addAll(viewers);
            for(UUID viewer:viewers)perViewer.computeIfAbsent(viewer,key->new ArrayList<>()).add(running);
        }
        long now=clock.getAsLong();
        for(UUID viewer:affected){
            var active=perViewer.getOrDefault(viewer,List.of());boolean typed=typedReserved(viewer,now)||active.stream().anyMatch(running->prospectiveWork(running,viewer,overrides.getOrDefault(running,work(running))).typed);
            int total=reservedExpressionCost(viewer,now,typed);
            for(Running running:active){Delivery delivery=running.deliveries.get(viewer);total+=Math.max(delivery==null?0:delivery.reservedCost,prospectiveWork(running,viewer,overrides.getOrDefault(running,work(running))).cost(typed));}
            if(total>MAX_ACTIVE_SCALAR_OPS)throw new AnimationCapacityException(VIEWER_SCALAR_OPERATIONS,total,MAX_ACTIVE_SCALAR_OPS);
        }
    }

    public void release(String pluginName) {
        check();
        var owner = owners.get(pluginName.toLowerCase(Locale.ROOT));
        if (owner != null) owner.close(EndReason.OWNER_CLOSED);
    }

    public void shutdown() {
        check();
        if (network.closed()) return;
        network.closeTransport();
        for (var owner : List.copyOf(owners.values())) owner.close(EndReason.BRIDGE_DISABLED);
        network.clear();
        pendingInvalidations.clear();
        retiringWork.clear();
        pendingStops.clear();
        stopRetries.clear();
        collectRetiredAssets();
    }

    @Override
    public Set<Capability> capabilities(UUID viewer) {
        check();
        return network.capabilities(viewer);
    }

    @Override
    public Map<String, Long> diagnostics() {
        check();
        collectRetiredAssets();
        var stats =
                new LinkedHashMap<>(
                        Map.of(
                                "owners",
                                (long) owners.size(),
                                "targets",
                                (long) targets.size(),
                                "layers",
                                targets.values().stream().mapToLong(t -> t.layers.size()).sum(),
                                "registeredClips",
                                (long) clipCount,
                                "clipBytes",
                                assetBytes));
        network.appendDiagnostics(stats);
        stats.put("decodedClipBytes", decodedAssetBytes);
        stats.put("rejectedViewerDeliveries", rejectedViewerDeliveries);
        stats.put("pendingStops", pendingStops.values().stream().mapToLong(Map::size).sum());
        stats.put("stopRetryAttempts", stopRetryAttempts);
        stats.put(
                "queuedLifecycle",
                owners.values().stream().mapToLong(owner -> owner.notices.size()).sum());
        return Map.copyOf(stats);
    }

    public Optional<TargetDetails> inspect(UUID id) {
        check();
        var target = targets.get(id);
        if (target == null) return Optional.empty();
        int viewers =
                (int)
                        target.layers.stream()
                                .flatMap(layer -> layer.deliveries.keySet().stream())
                                .distinct()
                                .count();
        return Optional.of(
                new TargetDetails(
                        id,
                        target.generation,
                        target.kind,
                        target.rig.id(),
                        target.tracked ? "platform_tracker" : "external",
                        viewers,
                        target.layers.size()));
    }

    public List<SessionDetails> sessions(UUID targetId) {
        check();
        long now = clock.getAsLong();
        return targets.values().stream()
                .filter(target -> targetId == null || target.id.equals(targetId))
                .flatMap(target -> target.layers.stream())
                .map(
                        layer -> {
                            if (layer instanceof PlaybackSession playback) {
                                double phase =
                                        AnimationMath.phase(
                                                playback.asset.clip,
                                                playback.playback.loop(),
                                                playback.playback.repetitions(),
                                                playback.position(now));
                                return new SessionDetails(
                                        layer.id,
                                        layer.target.id,
                                        layer.owner.name,
                                        layer.layer.id(),
                                        playback.asset.clip.id().value(),
                                        playback.playback.clock().name(),
                                        phase,
                                        layer.deliveries.size());
                            }
                            return new SessionDetails(
                                    layer.id,
                                    layer.target.id,
                                    layer.owner.name,
                                    layer.layer.id(),
                                    "stream",
                                    "REALTIME",
                                    Math.max(0, now - layer.started),
                                    layer.deliveries.size());
                        })
                .sorted(Comparator.comparing(SessionDetails::id))
                .toList();
    }

    public boolean stopSession(UUID id) {
        check();
        for (var target : targets.values())
            for (var layer : target.layers)
                if (layer.id.equals(id)) {
                    layer.close();
                    return true;
                }
        return false;
    }

    public Optional<AssetDetails> validateAsset(ActionId id) {
        check();
        var owner = owners.get(id.value().split(":", 2)[0]);
        var asset = owner == null ? null : owner.clips.get(id);
        if (asset == null) return Optional.empty();
        Clip decoded = AnimationWire.decodeClip(asset.data);
        if (!AnimationWire.hash(asset.data).equals(asset.hash)
                || !decoded.id().equals(asset.clip.id()))
            throw new IllegalStateException("Registered clip failed integrity check");
        return Optional.of(
                new AssetDetails(
                        id,
                        decoded.rig().id(),
                        decoded.tracks().size(),
                        decoded.tracks().stream().mapToInt(track -> track.keys().size()).sum(),
                        asset.data.length,
                        asset.hash));
    }

    public Map<String, Long> takeTiming() {
        check();
        if (tickSampleCount == 0) return Map.of();
        long[] sorted = Arrays.copyOf(tickSamples, tickSampleCount);
        Arrays.sort(sorted);
        tickSampleIndex = tickSampleCount = 0;
        return Map.of(
                "samples",
                (long) sorted.length,
                "p50_ns",
                percentile(sorted, .50),
                "p95_ns",
                percentile(sorted, .95),
                "p99_ns",
                percentile(sorted, .99));
    }

    private static long percentile(long[] sorted, double fraction) {
        return sorted[(int) Math.ceil(sorted.length * fraction) - 1];
    }

    public void negotiate(UUID viewer, long epoch) {
        negotiate(viewer, epoch, SCHEMA);
    }

    public void negotiate(UUID viewer, long epoch, int schema) {
        check();
        if(network.differentEpoch(viewer,epoch))disconnect(viewer);
        network.negotiate(viewer, epoch, schema);
    }

    public void assetReady(UUID viewer, String hash) {
        check();
        network.assetReady(viewer, hash);
    }

    public void assetMissing(UUID viewer, String hash) {
        check();
        if (!network.forgetAsset(viewer, hash)) return;
        for (ActorTarget target : targets.values()) {
            for (Running running : target.layers) {
                if (!(running instanceof PlaybackSession playback)
                        || !playback.asset.hash.equals(hash)) continue;
                if (playback.scene != null) {
                    for (Running role : playback.scene.members)
                        role.drop(viewer, EndReason.ASSET_MISSING, true);
                } else playback.drop(viewer, EndReason.ASSET_MISSING, true);
            }
        }
    }

    public void refresh(UUID viewer) {
        check();
        if (!network.requestRefresh(viewer)) return;
        for (ActorTarget target : targets.values())
            for (Running running : target.layers)
                running.drop(viewer, EndReason.VIEWER_TIMEOUT, true);
    }

    public void disconnect(UUID viewer) {
        check();
        if (!network.disconnect(viewer)) return;
        retiringWork.remove(viewer);
        clearStops(viewer);
        for (ActorTarget target : targets.values())
            for (Running running : target.layers)
                running.drop(viewer, EndReason.VIEWER_LEFT, false);
    }

    public void invalidate(UUID entity) {
        check();
        ActorTarget target = targets.get(entity);
        if (target != null && target.tracked) target.close(EndReason.TARGET_LOST);
    }

    /** Platform event ingress. Retirement and its callbacks run on the owner thread. */
    public void entityInvalidated(UUID entity) {
        if (Thread.currentThread() == thread) {
            invalidate(entity);
            return;
        }
        ActorTarget target = targets.get(entity);
        if (target != null && target.tracked) pendingInvalidations.add(target);
    }

    public void tick() {
        check();
        long started = LAB ? System.nanoTime() : 0;
        tickAnimations();
        if (LAB) {
            tickSamples[tickSampleIndex] = System.nanoTime() - started;
            tickSampleIndex = (tickSampleIndex + 1) % tickSamples.length;
            tickSampleCount = Math.min(tickSampleCount + 1, tickSamples.length);
        }
    }

    private void tickAnimations() {
        for (ActorTarget target : pendingInvalidations) {
            if (pendingInvalidations.remove(target) && targets.get(target.id) == target)
                target.close(EndReason.TARGET_LOST);
        }
        long now = clock.getAsLong();
        tickTime += 50;
        tickViewers.clear();
        liveViewers.clear();
        network.beginTick();
        retryStops(now);
        for (UUID viewer : List.copyOf(retiringWork.keySet())) retiringExpressionCost(viewer, now);
        var sceneBindings = new HashMap<ActorTarget, Map<UUID, Binding>>();
        for (ActorTarget target : List.copyOf(targets.values())) {
            Map<UUID, Binding> viewers;
            try {
                if (!target.provider.alive()) {
                    target.close(EndReason.TARGET_LOST);
                    continue;
                }
                if (target.layers.isEmpty()) continue;
                viewers = Map.copyOf(target.provider.viewers());
            } catch (RuntimeException error) {
                target.close(EndReason.PROVIDER_ERROR);
                errors.accept(error);
                continue;
            }
            if (target.closed) continue;
            if (!scenes.isEmpty()) sceneBindings.put(target, viewers);
            for (Running running : List.copyOf(target.layers)) running.update(viewers, now);
        }
        for (RunningScene scene : List.copyOf(scenes)) scene.update(sceneBindings, now);
        for (UUID viewer : tickViewers) network.submit(viewer,new TickClock(now,tickTime),at->{},why->{});
        for (UUID viewer : liveViewers) network.heartbeat(viewer, now);
        collectRetiredAssets();
        for (Owned owner : List.copyOf(owners.values())) owner.flush();
    }

    private void check() {
        if (Thread.currentThread() != thread)
            throw new IllegalStateException("Animation API requires the server thread");
    }

    private final class Owned implements Owner {
        final String name;
        final Map<ActionId, Rig> rigs = new HashMap<>();
        final Map<ActionId, AnimationAsset> clips = new HashMap<>();
        final Set<ActorTarget> owned = new HashSet<>();
        final Map<ActorTarget, Lease> trackedTargets = new HashMap<>();
        final Set<Running> sessions = new HashSet<>();
        final List<Observer> listeners = new ArrayList<>();
        final ArrayDeque<Notice> notices = new ArrayDeque<>();
        long noticeNumber;
        int skipped;
        boolean dispatching;
        boolean closed;

        Owned(String name) {
            this.name = name;
        }

        @Override
        public Subscription onLifecycle(Consumer<Lifecycle> listener) {
            live();
            if (listeners.size() >= 64)
                throw new IllegalStateException("Animation lifecycle listener limit");
            var observer = new Observer(noticeNumber, Objects.requireNonNull(listener));
            listeners.add(observer);
            return () -> {
                check();
                listeners.remove(observer);
            };
        }

        void emit(Lifecycle event) {
            if (listeners.isEmpty()) return;
            if (notices.size() == LIFECYCLE_LIMIT) {
                notices.removeFirst();
                if (skipped < Integer.MAX_VALUE) skipped++;
            }
            notices.addLast(new Notice(++noticeNumber, event));
        }

        void flush() {
            if (dispatching) return;
            dispatching = true;
            try {
                int remaining = notices.size();
                if (skipped != 0) {
                    int dropped = skipped;
                    skipped = 0;
                    notifyListeners(new Notice(noticeNumber, new LifecycleOverflow(dropped)));
                }
                while (!notices.isEmpty() && (closed || remaining-- > 0))
                    notifyListeners(notices.removeFirst());
            } finally {
                dispatching = false;
                if (closed) listeners.clear();
            }
        }

        private void notifyListeners(Notice notice) {
            for (Observer observer : List.copyOf(listeners)) {
                if (observer.subscribedAfter >= notice.number || !listeners.contains(observer))
                    continue;
                try {
                    observer.listener.accept(notice.event);
                } catch (RuntimeException exception) {
                    errors.accept(exception);
                }
            }
        }

        @Override
        public Rig registerRig(Rig rig) {
            live();
            if(rig.equals(dev.expertbridge.api.AvatarRigSchema.rig()))return rig;
            namespace(rig.id());
            if (rigs.size() >= 64 || rigs.putIfAbsent(rig.id(), rig) != null)
                throw new IllegalArgumentException("Duplicate rig or owner limit");
            return rig;
        }

        @Override
        public Clip registerClip(Clip clip) {
            return installClip(clip, false);
        }

        @Override
        public Clip replaceClip(Clip clip) {
            return installClip(clip, true);
        }

        private void validateClip(Clip clip) {
            namespace(clip.id());
            requireRig(clip.rig());
            if (!clip.scalarTracks().isEmpty() || clip.scalarProgram() != null)
                dev.expertbridge.api.AvatarRigSchema.validate(clip);
        }

        private void checkClipCapacity(int count, long encoded, long decoded) {
            if (count > MAX_CLIPS) throw new AnimationCapacityException(REGISTERED_CLIPS, count, MAX_CLIPS);
            if (decoded > MAX_CACHED_DECODED_BYTES)
                throw new AnimationCapacityException(DECODED_BYTES, decoded, MAX_CACHED_DECODED_BYTES);
            if (encoded > ASSET_BUDGET) throw new AnimationCapacityException(ENCODED_BYTES, encoded, ASSET_BUDGET);
        }

        private Clip installClip(Clip clip, boolean replace) {
            live();
            collectRetiredAssets();
            validateClip(clip);
            AnimationAsset old = clips.get(clip.id());
            if (replace ? old == null : old != null)
                throw new IllegalArgumentException("Clip registration state");
            byte[] data = AnimationWire.encodeClip(clip);
            long released = old != null && old.playing == 0 && !network.pinned(old) ? old.data.length : 0;
            long decoded = clip.estimatedDecodedBytes();
            long decodedReleased = old != null && old.playing == 0 && !network.pinned(old) ? old.clip.estimatedDecodedBytes() : 0;
            checkClipCapacity(clipCount + (old == null ? 1 : 0), assetBytes + data.length - released,
                    decodedAssetBytes + decoded - decodedReleased);
            if (old != null) unregister(old);
            install(new AnimationAsset(clip, data));
            return clip;
        }

        private void install(AnimationAsset asset) {
            clips.put(asset.clip.id(), asset);
            clipCount++;
            assetBytes += asset.data.length;
            decodedAssetBytes += asset.clip.estimatedDecodedBytes();
        }

        @Override public void registerClips(List<Clip> batch) {
            live();
            collectRetiredAssets();
            batch = List.copyOf(batch);
            if (batch.isEmpty() || batch.size() > MAX_CLIPS)
                throw new IllegalArgumentException("Clip batch size");
            var ids = new HashSet<ActionId>();
            var prepared = new ArrayList<AnimationAsset>();
            long encoded = assetBytes, decoded = decodedAssetBytes;
            // Validate and encode every member before checking aggregate cache pressure. A malformed
            // second role must never trigger eviction of a healthy previously registered pair.
            for (Clip clip : batch) {
                validateClip(clip);
                if (clips.containsKey(clip.id()) || !ids.add(clip.id()))
                    throw new IllegalArgumentException("Clip registration state");
                byte[] data = AnimationWire.encodeClip(clip);
                encoded += data.length;
                decoded += clip.estimatedDecodedBytes();
                // Still validate the rest of an over-budget batch, but never retain an unbounded
                // collection of encoded staging buffers for a batch that cannot be installed.
                if (encoded - assetBytes <= ASSET_BUDGET) prepared.add(new AnimationAsset(clip, data));
            }
            checkClipCapacity(clipCount + batch.size(), encoded, decoded);
            prepared.forEach(this::install);
        }

        @Override public boolean releaseClipsIfUnused(Set<ActionId> ids) {
            live();
            ids = Set.copyOf(ids);
            var releasable = new ArrayList<AnimationAsset>();
            for (ActionId id : ids) {
                namespace(id);
                AnimationAsset asset = clips.get(id);
                if (asset != null) {
                    if (asset.playing != 0 || network.pinned(asset)) return false;
                    releasable.add(asset);
                }
            }
            for (AnimationAsset asset : releasable) {
                clips.remove(asset.clip.id());
                unregister(asset);
            }
            return true;
        }

        @Override public boolean releaseClip(ActionId id){live();namespace(id);AnimationAsset old=clips.remove(id);if(old==null)return false;unregister(old);return true;}

        @Override public boolean prepareClip(UUID viewer,ActionId clip) {
            live();Objects.requireNonNull(viewer);namespace(clip);AnimationAsset asset=clips.get(clip);
            if(asset==null)throw new IllegalArgumentException("Unknown owned clip");return network.deliver(viewer,asset);
        }
        @Override public boolean clipReady(UUID viewer,ActionId clip) {
            live();Objects.requireNonNull(viewer);namespace(clip);AnimationAsset asset=clips.get(clip);
            return asset!=null&&network.supports(viewer,asset.clip)&&network.verified(viewer,asset.hash);
        }

        @Override
        public Target track(UUID entity) {
            live();
            var existing = targets.get(entity);
            if (existing != null && existing.tracked) return lease(existing);
            Tracked tracked = tracker.apply(entity);
            if (tracked == null)
                throw new IllegalArgumentException("Unsupported or unavailable entity");
            return lease(
                    create(
                            entity,
                            tracked.kind,
                            tracked.kind == Kind.WOLF ? WOLF : HUMANOID,
                            tracked.provider,
                            true));
        }

        private Lease lease(ActorTarget actor) {
            return trackedTargets.computeIfAbsent(
                    actor,
                    key -> {
                        var lease = new Lease(this, actor);
                        actor.leases.add(lease);
                        emit(actor.event(Optional.empty()));
                        return lease;
                    });
        }

        @Override
        public Target registerTarget(UUID id, Kind kind, Rig rig, TargetProvider provider) {
            live();
            requireRig(rig);
            if (kind != Kind.PACKET_NPC
                    && kind != Kind.NPC
                    && kind != Kind.MODEL
                    && kind != Kind.PREVIEW)
                throw new IllegalArgumentException("External actor renderer unavailable: " + kind);
            if (kind != Kind.MODEL && !rig.equals(HUMANOID))
                throw new IllegalArgumentException("NPC requires the built-in humanoid rig");
            if (kind == Kind.MODEL
                    && rig.bones().stream().anyMatch(b -> b.channels().contains(Channel.BEND)))
                throw new IllegalArgumentException("Visual model nodes do not support bend");
            return create(id, kind, rig, provider, false);
        }

        private ActorTarget create(
                UUID id, Kind kind, Rig rig, TargetProvider provider, boolean tracked) {
            Objects.requireNonNull(id);
            Objects.requireNonNull(provider);
            if (targets.size() >= TARGET_LIMIT || targets.containsKey(id))
                throw new IllegalArgumentException("Duplicate animation target or server limit");
            var target = new ActorTarget(this, id, ++generation, kind, rig, provider, tracked);
            targets.put(id, target);
            if (!tracked) {
                owned.add(target);
                emit(target.event(Optional.empty()));
            }
            return target;
        }

        @Override
        public Stream openStream(Target target, Layer layer) {
            return openStream(target, layer, null);
        }

        @Override
        public Stream openStream(Target target, Layer layer, Rig rig) {
            var actor = checkTarget(target, layer, rig);
            var stream =
                    new Streaming(
                            this, actor, layer, clock.getAsLong(), rig == null ? actor.rig : rig);
            attach(stream);
            return stream;
        }

        @Override
        public Playing play(Target target, Layer layer, ActionId clip, Playback playback) {
            var session = prepare(target, layer, clip, playback, clock.getAsLong());
            attach(session);
            return session;
        }

        @Override
        public Playing playTo(Target target, Layer layer, ActionId clip, Playback playback,
                              java.util.function.Predicate<UUID> audience) {
            Objects.requireNonNull(audience);
            var session = prepare(target, layer, clip, playback, clock.getAsLong());
            session.audience = audience;
            attach(session);
            return session;
        }

        @Override
        public Scene playScene(
                List<Role> roles,
                List<StreamRole> streamRoles,
                SceneStop policy,
                Set<UUID> consentingPlayers,
                Set<UUID> requiredViewers,
                Optional<SceneAnchor> anchor) {
            live();
            Objects.requireNonNull(policy);
            roles = List.copyOf(roles);
            streamRoles = List.copyOf(streamRoles);
            int count = roles.size() + streamRoles.size();
            // A one-role scene still uses exact asset readiness, consent and the shared scene clock.
            // Wire PlayGroup/SceneStart and clients already accept nonempty groups of 1..8.
            if (count < 1 || count > 8 || !network.hasViewers(requiredViewers))
                throw new IllegalArgumentException(
                        "Scene participants or required viewer capabilities");
            long started = clock.getAsLong();
            var prepared = new LinkedHashMap<String, Running>();
            var participants = new HashSet<UUID>();
            for (Role role : roles) {
                var playback =
                        prepare(role.target(), role.layer(), role.clip(), role.playback(), started);
                addRole(prepared, participants, consentingPlayers, role.name(), playback);
            }
            for (StreamRole role : streamRoles) {
                var actor = checkTarget(role.target(), role.layer(), role.rig());
                var stream = new Streaming(this, actor, role.layer(), started, role.rig()==null?actor.rig:role.rig());
                addRole(prepared, participants, consentingPlayers, role.name(), stream);
            }
            anchor.ifPresent(
                    value -> {
                        if (!prepared.keySet().containsAll(value.offsets().keySet()))
                            throw new IllegalArgumentException("Unknown role in anchor offsets");
                        for (Running member : prepared.values()) {
                            if (member.target.kind == Kind.PREVIEW
                                    || member.target.rig.bones().stream()
                                            .noneMatch(
                                                    bone ->
                                                            bone.id().equals("root")
                                                                    && bone.channels()
                                                                            .containsAll(
                                                                                    Set.of(
                                                                                            Channel
                                                                                                    .ROTATION,
                                                                                            Channel
                                                                                                    .TRANSLATION))))
                                throw new IllegalArgumentException(
                                        "Role does not have an alignable world root");
                            if (!member.layer.mask().isEmpty()
                                    && !member.layer
                                            .mask()
                                            .getOrDefault("root", Set.of())
                                            .containsAll(
                                                    Set.of(Channel.ROTATION, Channel.TRANSLATION)))
                                throw new IllegalArgumentException(
                                        "Scene anchor requires root channels in the layer mask");
                        }
                    });
            var scene =
                    new RunningScene(
                            prepared,
                            policy,
                            Set.copyOf(requiredViewers),
                            started,
                            anchor.orElse(null));
            for (Running member : prepared.values()) member.scene = scene;
            checkExpressionAdmission(prepared.values());
            scenes.add(scene);
            emit(new SceneEvent(scene.id, SceneState.PREPARING));
            for (Running member : prepared.values()) attachUnchecked(member);
            return scene;
        }

        private void addRole(
                Map<String, Running> roles,
                Set<UUID> participants,
                Set<UUID> consent,
                String name,
                Running running) {
            if (running.target.kind == Kind.PLAYER && !consent.contains(running.target.id))
                throw new IllegalArgumentException("Missing player consent for role " + name);
            if (!participants.add(running.target.id) || roles.putIfAbsent(name, running) != null)
                throw new IllegalArgumentException("Scene roles and targets must be unique");
        }

        private PlaybackSession prepare(
                Target target, Layer layer, ActionId clip, Playback playback, long started) {
            live();
            AnimationAsset asset = clips.get(clip);
            if (asset == null) throw new IllegalArgumentException("Unknown clip");
            var actor = checkTarget(target, layer, asset.clip.rig());
            if (layer.blend() == Blend.ADDITIVE && (
                    asset.clip.scalarTracks().stream().anyMatch(t -> dev.expertbridge.api.AvatarRigSchema.isDiscrete(t.target()))
                    || asset.clip.scalarProgram() != null && asset.clip.scalarProgram().outputs().stream().anyMatch(o -> dev.expertbridge.api.AvatarRigSchema.isDiscrete(o.target()))))
                throw new IllegalArgumentException("Discrete scalar channels require replacement layers");
            if (playback.mirror() && (asset.clip.requiresScalarCurves() || !actor.rig.equals(HUMANOID) && !actor.rig.equals(WOLF)))
                throw new IllegalArgumentException("Rig has no built-in mirror profile");
            if (playback.offsetMs()
                            >= AnimationMath.end(
                                    asset.clip, playback.loop(), playback.repetitions())
                    && playback.loop() != Loop.HOLD)
                throw new IllegalArgumentException("Playback starts past the end");
            return new PlaybackSession(this, actor, layer, started, asset, playback);
        }

        private ActorTarget checkTarget(Target target, Layer layer, Rig requestedRig) {
            live();
            ActorTarget actor =
                    switch (target) {
                        case Lease lease when !lease.closed && lease.owner == this -> lease.actor;
                        case ActorTarget external
                                when !external.tracked && external.owner == this ->
                                external;
                        default ->
                                throw new IllegalArgumentException(
                                        "Invalid or foreign animation target");
                    };
            if (targets.get(actor.id) != actor || actor.closed)
                throw new IllegalArgumentException("Animation target closed");
            if (actor.layers.size() >= LAYER_LIMIT
                    || actor.layers.stream()
                            .anyMatch(r -> r.owner == this && r.layer.id().equals(layer.id())))
                throw new IllegalStateException("Duplicate animation layer or target limit");
            Rig rig = requestedRig == null ? actor.rig : requestedRig;
            if (!Animations.acceptsRig(actor.rig, rig) && !(actor.kind==Kind.PLAYER&&rig.equals(dev.expertbridge.api.AvatarRigSchema.rig())&&avatarAdmission.accepts(name,actor.id,null)))
                throw new IllegalArgumentException("Rig incompatible with target");
            for (var entry : layer.mask().entrySet()) {
                if (rig.bones().stream()
                        .noneMatch(
                                b ->
                                        b.id().equals(entry.getKey())
                                                && b.channels().containsAll(entry.getValue())))
                    throw new IllegalArgumentException(
                            "Unknown mask bone/channel: " + entry.getKey());
            }
            return actor;
        }

        private void attach(Running session) {
            checkExpressionAdmission(List.of(session));
            attachUnchecked(session);
        }

        private void attachUnchecked(Running session) {
            sessions.add(session);
            session.target.layers.add(session);
            if (session instanceof PlaybackSession playback) playback.asset.playing++;
            emit(session.event(Optional.empty()));
        }

        @Override
        public void close() {
            close(EndReason.REQUESTED);
        }

        void close(EndReason reason) {
            check();
            if (closed) return;
            closed = true;
            for (Running running : List.copyOf(sessions))
                running.finish(running.layer.fadeOutMs(), reason);
            for (Lease lease : List.copyOf(trackedTargets.values())) lease.close(reason);
            for (ActorTarget actor : List.copyOf(owned)) actor.close(reason);
            clips.values().forEach(ServerAnimations.this::unregister);
            clips.clear();
            rigs.clear();
            owners.remove(name, this);
            flush();
        }

        private void live() {
            check();
            if (closed) throw new IllegalStateException("Animation owner closed");
        }

        private void namespace(ActionId id) {
            if (!id.value().startsWith(name + ":"))
                throw new IllegalArgumentException("Asset outside owner namespace");
        }

        private void requireRig(Rig rig) {
            if (!rig.equals(HUMANOID)
                    && !rig.equals(HUMANOID_HELD_ITEMS)
                    && !rig.equals(WOLF)
                    && !rig.equals(dev.expertbridge.api.AvatarRigSchema.rig())
                    && !rig.equals(rigs.get(rig.id())))
                throw new IllegalArgumentException("Rig is not registered");
        }
    }

    private void unregister(AnimationAsset asset) {
        asset.registered = false;
        clipCount--;
        retiredAssets.add(asset);
        collectRetiredAssets();
    }

    private void collectRetiredAssets() {
        network.expireTransfers();
        for (var iterator = retiredAssets.iterator(); iterator.hasNext();) {
            AnimationAsset asset = iterator.next();
            if (asset.playing != 0 || network.pinned(asset)) continue;
            assetBytes -= asset.data.length;
            decodedAssetBytes -= asset.clip.estimatedDecodedBytes();
            iterator.remove();
        }
    }

    private final class Lease implements Target {
        private final Owned owner;
        private final ActorTarget actor;
        private boolean closed;

        Lease(Owned owner, ActorTarget actor) {
            this.owner = owner;
            this.actor = actor;
        }

        @Override
        public UUID id() {
            return actor.id;
        }

        @Override
        public long generation() {
            return actor.generation;
        }

        @Override
        public Kind kind() {
            return actor.kind;
        }

        @Override
        public Rig rig() {
            return actor.rig;
        }

        @Override
        public void close() {
            close(EndReason.REQUESTED);
        }

        void close(EndReason reason) {
            check();
            if (closed) return;
            for (Running running : List.copyOf(actor.layers))
                if (running.owner == owner) running.finish(running.layer.fadeOutMs(), reason);
            detach(reason);
            if (actor.leases.isEmpty()) actor.close(reason);
        }

        void detach(EndReason reason) {
            closed = true;
            owner.trackedTargets.remove(actor, this);
            actor.leases.remove(this);
            owner.emit(actor.event(Optional.of(reason)));
        }
    }

    private final class ActorTarget implements Target {
        final Owned owner;
        final UUID id;
        final long generation;
        final Kind kind;
        final Rig rig;
        final TargetProvider provider;
        final boolean tracked;
        final Set<Lease> leases = new HashSet<>();
        final List<Running> layers = new ArrayList<>();
        boolean closed;

        ActorTarget(
                Owned owner,
                UUID id,
                long generation,
                Kind kind,
                Rig rig,
                TargetProvider provider,
                boolean tracked) {
            this.owner = owner;
            this.id = id;
            this.generation = generation;
            this.kind = kind;
            this.rig = rig;
            this.provider = provider;
            this.tracked = tracked;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public long generation() {
            return generation;
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public Rig rig() {
            return rig;
        }

        @Override
        public void close() {
            close(EndReason.REQUESTED);
        }

        void close(EndReason reason) {
            check();
            if (closed) return;
            closed = true;
            for (Running running : List.copyOf(layers)) running.finish(0, reason);
            targets.remove(id, this);
            for (Lease lease : List.copyOf(leases)) lease.detach(reason);
            if (owner.owned.remove(this)) owner.emit(event(Optional.of(reason)));
        }

        TargetEvent event(Optional<EndReason> end) {
            return new TargetEvent(id, generation, kind, end);
        }
    }

    private abstract class Running implements Session {
        final Owned owner;
        final ActorTarget target;
        final Layer layer;
        final UUID id = UUID.randomUUID();
        long started;
        final Map<UUID, Delivery> deliveries = new HashMap<>();
        final Map<UUID, Delivery> pendingDeliveries=new HashMap<>();
        final Set<Delivery> cancelledPending=Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<UUID,Long> deliveredVersions=new HashMap<>();
        long changeVersion;
        Map<UUID,Binding> latestBindings=Map.of();
        final Set<UUID> budgetRejected = new HashSet<>();
        RunningScene scene;
        Transform rootAlignment;
        boolean active = true;
        boolean changed = true;

        Running(Owned owner, ActorTarget target, Layer layer, long started) {
            this.owner = owner;
            this.target = target;
            this.layer = layer;
            this.started = started;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public boolean active() {
            check();
            return active;
        }

        @Override
        public void close() {
            finish(layer.fadeOutMs(), EndReason.REQUESTED);
        }

        final void finish(int fade, EndReason reason) {
            check();
            if (!active) return;
            active = false;
            owner.sessions.remove(this);
            target.layers.remove(this);
            if (this instanceof PlaybackSession playback) {
                AnimationAsset asset = playback.asset;
                if (--asset.playing == 0 && !asset.registered) collectRetiredAssets();
            }
            deliveries.forEach(
                    (viewer, delivery) -> {
                        stopDelivery(viewer, delivery, fade, deliveryCost(delivery),delivery.acceptedWork);
                        deliveryEvent(viewer, delivery, Optional.of(reason));
                    });
            deliveries.clear();
            owner.emit(event(Optional.of(reason)));
            if (scene != null) scene.participantEnded();
        }

        SessionEvent event(Optional<EndReason> end) {
            return new SessionEvent(target.id, target.generation, id, layer.id(), end);
        }

        void deliveryEvent(UUID viewer, Delivery delivery, Optional<EndReason> end) {
            if (owner.listeners.isEmpty()) return;
            owner.emit(
                    new DeliveryEvent(
                            target.id,
                            target.generation,
                            id,
                            delivery.session,
                            viewer,
                            delivery.binding,
                            end));
        }

        void rejectBudget(UUID viewer) {
            if (!budgetRejected.add(viewer)) return;
            rejectedViewerDeliveries++;
            owner.emit(new DeliveryRejected(target.id, target.generation, id, viewer, EndReason.RENDER_BUDGET_EXCEEDED));
        }

        void delivered(UUID viewer, Delivery delivery) {
            budgetRejected.remove(viewer);
            deliveries.put(viewer, delivery);
            acceptedWork(this,viewer,delivery);
            deliveryEvent(viewer, delivery, Optional.empty());
        }

        boolean avatarAllowed(UUID viewer,Binding binding){
            Rig rig=this instanceof Streaming stream?stream.rig:((PlaybackSession)this).asset.clip.rig();
            return !rig.equals(dev.expertbridge.api.AvatarRigSchema.rig())||avatarAdmission.accepts(owner.name,binding.entityUuid(),viewer);
        }

                java.util.function.Predicate<UUID> audience = viewer -> true;

        final void update(Map<UUID, Binding> viewers, long now) {
            if (!active || expired(now)) return;
            // Filtering is owner/playback-local: a private spell cannot restrict other consumers
            // of the same tracked actor, or leak its layer through the global target provider.
            try {
                var permitted = new LinkedHashMap<UUID, Binding>();
                for (var entry : viewers.entrySet())
                    if (audience.test(entry.getKey())&&avatarAllowed(entry.getKey(),entry.getValue())) permitted.put(entry.getKey(), entry.getValue());
                viewers = permitted;
            } catch (RuntimeException error) {
                finish(0, EndReason.PROVIDER_ERROR);
                return;
            }
            for (var it = deliveries.entrySet().iterator(); it.hasNext(); ) {
                var entry = it.next();
                if (!entry.getValue().binding.equals(viewers.get(entry.getKey()))||!supports(entry.getKey())||!bindingSupported(entry.getValue().binding)) {
                    stopDelivery(entry.getKey(), entry.getValue(), 0, deliveryCost(entry.getValue()),entry.getValue().acceptedWork);
                    deliveryEvent(
                            entry.getKey(),
                            entry.getValue(),
                            Optional.of(EndReason.BINDING_CHANGED));
                    it.remove();
                }
            }
            latestBindings=Map.copyOf(viewers);
            budgetRejected.retainAll(viewers.keySet());
            if (!ready(now)) return;
            boolean retry = false;
            for (var entry : viewers.entrySet()) {
                UUID viewer = entry.getKey();
                if (!supports(viewer) || !bindingSupported(entry.getValue())) continue;
                if(pendingDeliveries.containsKey(viewer))continue;
                Delivery delivery = deliveries.get(viewer);
                if (delivery == null) {
                    if (scene != null || stopsPending(viewer)) continue;
                    if (!fitsViewer(viewer, List.of(this), now)) { rejectBudget(viewer); continue; }
                    delivery = new Delivery(entry.getValue(), UUID.randomUUID());
                    queueState(viewer,delivery,now,true);
                } else if(changed||deliveredVersions.getOrDefault(viewer,-1L)!=changeVersion){
                    // Negotiation/audiences can change after publish preflight. Recheck upgrades
                    // even for an existing delivery before replacing its accepted snapshot.
                    if(!fitsViewer(viewer,List.of(this),now)){rejectBudget(viewer);retry=true;continue;}
                    if(!queueState(viewer,delivery,now,false))retry=true;
                }
                if (deliveries.containsKey(viewer) && this instanceof PlaybackSession playback)
                    playback.trackClock(viewer);
            }
            changed = retry;
        }

        boolean queueState(UUID viewer,Delivery delivery,long now,boolean initial){
            if(pendingDeliveries.containsKey(viewer))return false;
            long version=changeVersion;Work snapshot=work(this);pendingDeliveries.put(viewer,delivery);
            boolean admitted=false;try{admitted=sendState(viewer,delivery,now,initial,at->{
                if(!pendingDeliveries.remove(viewer,delivery))return;
                if(cancelledPending.remove(delivery)||!active||target.closed||!delivery.binding.equals(latestBindings.get(viewer))){
                    delivery.acceptedWork=snapshot;delivery.typed=snapshot.typed;
                    stopDelivery(viewer,delivery,0,snapshot.base,snapshot);return;
                }
                if(initial){budgetRejected.remove(viewer);deliveries.put(viewer,delivery);acceptedWork(viewer,delivery,snapshot);deliveryEvent(viewer,delivery,Optional.empty());}
                else if(deliveries.get(viewer)==delivery){acceptedWork(viewer,delivery,snapshot);budgetRejected.remove(viewer);}
                deliveredVersions.put(viewer,version);
            },why->{pendingDeliveries.remove(viewer,delivery);cancelledPending.remove(delivery);});
            return admitted;}finally{if(!admitted){pendingDeliveries.remove(viewer,delivery);cancelledPending.remove(delivery);}}
        }

        void drop(UUID viewer, EndReason reason, boolean notifyPeer) {
            Delivery pending=pendingDeliveries.get(viewer);if(pending!=null)cancelledPending.add(pending);
            deliveredVersions.remove(viewer);
            budgetRejected.remove(viewer);
            Delivery previous = deliveries.remove(viewer);
            if (previous == null) return;
            if (notifyPeer) stopDelivery(viewer, previous, 0, deliveryCost(previous),previous.acceptedWork);
            deliveryEvent(viewer, previous, Optional.of(reason));
        }

        boolean bindingSupported(Binding binding) {
            return (target.kind == Kind.MODEL) == (binding.modelGeneration() > 0)
                    && (target.kind == Kind.PREVIEW) == !binding.previewNode().isEmpty();
        }

        Actor actor(Delivery delivery) {
            return new Actor(target.id, target.generation, target.kind, delivery.binding);
        }

        boolean ready(long now) {
            return true;
        }

        boolean preparing() {
            return scene != null && scene.state == SceneState.PREPARING;
        }

        void startScene(long now) {
            started = now;
        }

        abstract boolean supports(UUID viewer);

        abstract boolean sceneReady(UUID viewer);

        abstract Message message(Delivery delivery, long now, boolean initial);

        abstract boolean expired(long now);

        abstract boolean sendState(UUID viewer, Delivery delivery, long now, boolean initial,LongConsumer committed,Consumer<String> failed);
    }

    private final class RunningScene implements Scene {
        private final UUID id = UUID.randomUUID();
        private final Map<String, Playing> roles;
        private final Map<String, Stream> streams;
        private final List<Running> members;
        private final Map<String, Running> named;
        private final SceneAnchor anchor;
        private final SceneStop policy;
        private final Set<UUID> required;
        private final long queued;
        private SceneState state = SceneState.PREPARING;
        private final Map<UUID,Object> pendingDispatch=new HashMap<>();

        RunningScene(
                Map<String, Running> roles,
                SceneStop policy,
                Set<UUID> required,
                long queued,
                SceneAnchor anchor) {
            var clips = new LinkedHashMap<String, Playing>();
            var streams = new LinkedHashMap<String, Stream>();
            roles.forEach(
                    (name, member) -> {
                        if (member instanceof Playing playing) clips.put(name, playing);
                        else if (member instanceof Stream stream) streams.put(name, stream);
                    });
            this.roles = Collections.unmodifiableMap(clips);
            this.streams = Collections.unmodifiableMap(streams);
            this.members = List.copyOf(roles.values());
            this.named = new LinkedHashMap<>(roles);
            this.anchor = anchor;
            this.policy = policy;
            this.required = required;
            this.queued = queued;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public Map<String, Playing> roles() {
            return roles;
        }

        @Override
        public Map<String, Stream> streams() {
            return streams;
        }

        @Override
        public SceneState state() {
            check();
            return state;
        }

        @Override
        public boolean active() {
            check();
            return state == SceneState.PREPARING || state == SceneState.RUNNING;
        }

        @Override
        public void close() {
            finish(SceneState.STOPPED);
        }

        private void finish(SceneState outcome) {
            check();
            if (!active()) return;
            state = outcome;
            scenes.remove(this);
            members.forEach(
                    member -> member.finish(member.layer.fadeOutMs(), EndReason.SCENE_ENDED));
            members.getFirst().owner.emit(new SceneEvent(id, state));
        }

        void participantEnded() {
            if (state == SceneState.PREPARING
                    || policy == SceneStop.ALL_ON_PARTICIPANT_END
                    || members.stream().noneMatch(member -> member.active)) close();
        }

        void update(Map<ActorTarget, Map<UUID, Binding>> bindings, long now) {
            if (!active()) return;
            if (state == SceneState.PREPARING) {
                if (now - queued >= SCENE_READY_TIMEOUT) {
                    finish(SceneState.VIEWER_TIMEOUT);
                    return;
                }
                boolean ready =
                        members.stream()
                                .noneMatch(
                                        member ->
                                                member instanceof Streaming stream
                                                        && stream.revision == 0);
                for (UUID viewer : required) {
                    if (!network.hasViewer(viewer) || stopsPending(viewer)) {
                        ready = false;
                        continue;
                    }
                    for (Running playback : members) {
                        Binding binding =
                                bindings.getOrDefault(playback.target, Map.of()).get(viewer);
                        if (binding == null
                                || !playback.avatarAllowed(viewer,binding)
                                || !playback.bindingSupported(binding)
                                || !playback.supports(viewer)
                                || !playback.sceneReady(viewer)) ready = false;
                    }
                }
                if (!ready) return;
                for (UUID viewer : required) if (!fitsViewer(viewer, members, now)) {
                    for (Running member : members) member.rejectBudget(viewer);
                    finish(SceneState.RENDER_BUDGET_EXCEEDED);
                    return;
                }
                if (anchor != null) {
                    try {
                        for (var entry : named.entrySet()) {
                            Running member = entry.getValue();
                            member.rootAlignment =
                                    AnimationMath.align(
                                            member.target.provider.root().orElseThrow(),
                                            anchor,
                                            entry.getKey());
                        }
                    } catch (RuntimeException invalid) {
                        finish(SceneState.ANCHOR_UNAVAILABLE);
                        return;
                    }
                }
                for (Running member : members) member.startScene(now);
                state = SceneState.RUNNING;
                members.getFirst().owner.emit(new SceneEvent(id, state));
            }

            var missing = new LinkedHashMap<UUID, List<Running>>();
            for (Running playback : members) {
                if (!playback.active) continue;
                for (var viewer : bindings.getOrDefault(playback.target, Map.of()).entrySet()) {
                    if (playback.supports(viewer.getKey())
                            && playback.avatarAllowed(viewer.getKey(),viewer.getValue())
                            && playback.bindingSupported(viewer.getValue())
                            && !playback.deliveries.containsKey(viewer.getKey()))
                        missing.computeIfAbsent(viewer.getKey(), key -> new ArrayList<>())
                                .add(playback);
                }
            }
            for (var entry : missing.entrySet()) {
                UUID viewer = entry.getKey();
                if (stopsPending(viewer)||pendingDispatch.containsKey(viewer)) continue;
                boolean ready = true;
                for (Running playback : entry.getValue())
                    if (!playback.sceneReady(viewer)) ready = false;
                if (!ready) continue;
                if (!fitsViewer(viewer, entry.getValue(), now)) {
                    for (Running member : entry.getValue()) member.rejectBudget(viewer);
                    if (required.contains(viewer)) { finish(SceneState.RENDER_BUDGET_EXCEEDED); return; }
                    continue;
                }
                var group = new ArrayList<Message>();
                var deliveries = new LinkedHashMap<Running, Delivery>();
                for (Running playback : entry.getValue()) {
                    Binding binding = bindings.get(playback.target).get(viewer);
                    var delivery = new Delivery(binding, UUID.randomUUID());
                    deliveries.put(playback, delivery);
                    group.add(playback.message(delivery, now, true));
                }
                Message initial =
                        group.stream().allMatch(Play.class::isInstance)
                                ? new PlayGroup(group.stream().map(Play.class::cast).toList())
                                : new SceneStart(group);
                Object token=new Object();pendingDispatch.put(viewer,token);
                Map<Running,Work> snapshots=new IdentityHashMap<>();Map<Running,Long> versions=new IdentityHashMap<>();deliveries.forEach((member,delivery)->{snapshots.put(member,work(member));versions.put(member,member.changeVersion);});
                LongConsumer commit=at->{
                    if(!pendingDispatch.remove(viewer,token))return;
                    deliveries.forEach((member,delivery)->{
                        Work snapshot=snapshots.get(member);
                        if(!member.active||member.target.closed||!delivery.binding.equals(member.latestBindings.get(viewer))){delivery.acceptedWork=snapshot;delivery.typed=snapshot.typed;stopDelivery(viewer,delivery,0,snapshot.base,snapshot);return;}
                        member.deliveries.put(viewer,delivery);acceptedWork(viewer,delivery,snapshot);member.deliveryEvent(viewer,delivery,Optional.empty());member.deliveredVersions.put(viewer,versions.get(member));
                        if(member instanceof PlaybackSession playback)playback.trackClock(viewer);
                    });
                };
                Consumer<String> failure=why->pendingDispatch.remove(viewer,token);
                boolean admitted=false;try{admitted=initial instanceof SceneStart batch?network.submitScene(viewer,batch,commit,failure):network.submit(viewer,initial,commit,failure);}
                finally{if(!admitted)pendingDispatch.remove(viewer,token);}
            }
        }
    }

    private final class Streaming extends Running implements Stream {
        long revision, sampled, lastDelivery = Long.MIN_VALUE;
        Map<String, Transform> pose = Map.of();
        ScalarPose scalarPose = new ScalarPose(Map.of());
        boolean scalarSession,binary32Session;
        int peakScalarTargets,peakBinary32Targets;

        final Rig rig;

        Streaming(Owned owner, ActorTarget target, Layer layer, long started, Rig rig) {
            super(owner, target, layer, started);
            this.rig = rig;
        }

        @Override
        boolean supports(UUID viewer) {
            return network.supports(viewer, rig)
                    && (!scalarSession || network.capabilities(viewer).contains(Capability.SCALAR_CURVES))
                    && (!binary32Session || network.capabilities(viewer).contains(Capability.BINARY32_DATA));
        }

        @Override
        public boolean publish(PoseFrame frame) {
            check();
            if (!active
                    || frame.revision() <= revision
                    || frame.baseline() != 0 && frame.baseline() != revision) return false;
            rig.validate(frame.pose());
            for (var entry : frame.clear().entrySet()) {
                if (rig.bones().stream()
                        .noneMatch(
                                b ->
                                        b.id().equals(entry.getKey())
                                                && b.channels().containsAll(entry.getValue())))
                    throw new IllegalArgumentException("Unknown clear channel: " + entry.getKey());
            }
            if (frame.scalarPose() != null) {
                if (!rig.equals(dev.expertbridge.api.AvatarRigSchema.rig()))
                    throw new IllegalArgumentException("Scalar stream requires a registered segmented-avatar rig");
                dev.expertbridge.api.AvatarRigSchema.validate(frame.scalarPose());
                if (layer.blend() == Blend.ADDITIVE && frame.scalarPose().values().keySet().stream().anyMatch(dev.expertbridge.api.AvatarRigSchema::isDiscrete))
                    throw new IllegalArgumentException("Discrete scalar channels require replacement layers");
            }
            ScalarPose nextScalars = AnimationMath.applyScalars(scalarPose, frame);
            var nextPose=AnimationMath.apply(pose,frame);
            int nextTotal=Math.max(peakScalarTargets,nextScalars.values().size()+nextScalars.binary32().size());
            int nextTyped=Math.max(peakBinary32Targets,nextScalars.binary32().size());
            boolean nextBinary32=binary32Session||nextScalars.requiresBinary32Data();
            checkExpressionAdmission(List.of(this),Map.of(this,new Work(2*BINARY32_STREAM_ENDPOINT_OPS*nextTyped,nextTotal,nextBinary32)));
            pose=nextPose;
            scalarPose=nextScalars;peakScalarTargets=nextTotal;peakBinary32Targets=nextTyped;binary32Session=nextBinary32;
            scalarSession |= frame.scalarPose() != null;
            sampled = clock.getAsLong();
            revision = frame.revision();
            changed = true;changeVersion++;
            return true;
        }

        @Override
        void startScene(long now) {
            super.startScene(now);
            sampled = now;
        }

        @Override
        boolean sceneReady(UUID viewer) {
            return revision != 0;
        }

        @Override
        boolean expired(long now) {
            if (preparing() || now - (revision == 0 ? started : sampled) < TTL) return false;
            finish(layer.fadeOutMs(), EndReason.STREAM_EXPIRED);
            return true;
        }

        @Override
        boolean ready(long now) {
            return revision != 0 && (lastDelivery == Long.MIN_VALUE || now - lastDelivery >= 50);
        }

        @Override
        boolean sendState(UUID viewer, Delivery delivery, long now, boolean initial,LongConsumer committed,Consumer<String> failed) {
            return network.submit(viewer,message(delivery,now,initial),at->{lastDelivery=at;committed.accept(at);},failed);
        }

        @Override
        Pose message(Delivery delivery, long now, boolean initial) {
            return new Pose(
                    actor(delivery),
                    delivery.session,
                    id,
                    initial,
                    layer,
                    started,
                    sampled,
                    AnimationMath.alignRoot(pose, rootAlignment),
                    scalarSession ? scalarPose : null);
        }
    }

    private final class PlaybackSession extends Running implements Playing {
        final AnimationAsset asset;
        final Playback playback;
        long anchored;
        double position;
        float speed;
        boolean paused;
        int markerRevision;

        PlaybackSession(
                Owned owner,
                ActorTarget target,
                Layer layer,
                long started,
                AnimationAsset asset,
                Playback playback) {
            super(owner, target, layer, started);
            this.asset = asset;
            this.playback = playback;
            anchored = timeline(started);
            position = playback.offsetMs();
            speed = playback.speed();
        }

        void trackClock(UUID viewer) {
            liveViewers.add(viewer);
            if (playback.clock() == Clock.SERVER_TICKS && !paused) tickViewers.add(viewer);
        }

        long timeline(long now) {
            return playback.clock() == Clock.SERVER_TICKS ? tickTime : now;
        }

        @Override
        boolean supports(UUID viewer) {
            return network.supports(viewer, asset.clip);
        }

        @Override
        boolean sceneReady(UUID viewer) {
            return network.deliver(viewer, asset);
        }

        @Override
        void startScene(long now) {
            super.startScene(now);
            anchored = timeline(now);
        }

        double position(long now) {
            return Math.min(
                    AnimationMath.end(asset.clip, playback.loop(), playback.repetitions()),
                    position
                            + (paused || preparing()
                                    ? 0
                                    : Math.max(0, timeline(now) - anchored) * speed));
        }

        private void anchor() {
            check();
            if (!active) throw new IllegalStateException("Playback closed");
            long now = clock.getAsLong();
            position = position(now);
            anchored = timeline(now);
            changed = true;changeVersion++;
        }

        @Override
        public void pause() {
            anchor();
            paused = true;
        }

        @Override
        public void resume() {
            anchor();
            paused = false;
        }

        @Override
        public void seek(int positionMs) {
            if (positionMs < 0
                    || positionMs
                            > AnimationMath.end(
                                    asset.clip, playback.loop(), playback.repetitions()))
                throw new IllegalArgumentException("Seek outside timeline");
            anchor();
            position = positionMs;
            markerRevision++;
        }

        @Override
        public void speed(float multiplier) {
            new Playback(playback.loop(), playback.repetitions(), multiplier, 0, playback.mirror());
            anchor();
            speed = multiplier;
        }

        @Override
        boolean expired(long now) {
            if (preparing()
                    || paused
                    || playback.loop() == Loop.HOLD
                    || position(now)
                            < AnimationMath.end(
                                    asset.clip, playback.loop(), playback.repetitions()))
                return false;
            finish(layer.fadeOutMs(), EndReason.CLIP_FINISHED);
            return true;
        }

        @Override
        boolean sendState(UUID viewer, Delivery delivery, long now, boolean initial,LongConsumer committed,Consumer<String> failed) {
            if (!network.deliver(viewer, asset)) return false;
            return network.submit(viewer,message(delivery,now,initial),committed,failed);
        }

        @Override
        Play message(Delivery delivery, long now, boolean initial) {
            return new Play(
                    actor(delivery),
                    delivery.session,
                    id,
                    initial,
                    layer,
                    started,
                    now,
                    asset.hash,
                    playback.loop(),
                    playback.repetitions(),
                    speed,
                    position(now),
                    paused,
                    playback.mirror(),
                    playback.clock(),
                    tickTime,
                    markerRevision,
                    rootAlignment);
        }
    }
}
