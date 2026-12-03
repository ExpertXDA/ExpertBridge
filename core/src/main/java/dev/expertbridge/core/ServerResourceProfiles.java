package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ResourceProfiles;
import dev.expertbridge.api.Subscription;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Aggregates the existing admission and readiness owners. It never schedules a native apply. */
final class ServerResourceProfiles implements ResourceProfiles {
    private static final int MAX_PROVIDERS = 32, MAX_PROFILES = 64;
    private static final int MAX_PENDING = 1024, PROFILES_PER_TICK = 16, REQUESTS_PER_PROFILE = 8;
    private static final int MAX_CATALOG_COMPONENTS = 32;
    private static final long IDLE_MILLIS = 60_000, WATCHDOG_MILLIS = 180_000;
    private static final long MAX_ESTIMATED_CPU = 256L << 20, MAX_ESTIMATED_GPU = 256L << 20;
    private static final long MAX_REGISTERED_ARCHIVES = 64L << 20;

    record Session(long epoch, String backend, boolean active) {
        boolean sameConnection(Session other) {
            return other != null && epoch == other.epoch && backend.equals(other.backend);
        }
    }

    private record Compiled(Profile profile, List<Entry> order, Set<ActionId> required, List<Entry> preparation) {}
    private record Key(Registration owner, UUID viewer, ActionId profile) {}
    private record CatalogKey(Registration owner, UUID viewer, ActionId id) {}
    private record Identity(long revision, long generation) {}
    private record PackState(Session session, OrdinaryPack offer, ItemState state) {}

    private static final class Work {
        final Key key;
        final Compiled profile;
        final Session session;
        long started, progressedAt;
        int cursor;
        boolean announced, wasReady, expired;
        Stage stage = Stage.PREPARING;
        final Set<ActionId> pinned = new HashSet<>();
        final Set<ActionId> readyEntries = new HashSet<>();
        final Map<ActionId, Long> transferred = new HashMap<>();

        Work(Key key, Compiled profile, Session session, long started) {
            this.key = key;
            this.profile = profile;
            this.session = session;
            this.started = started;
            this.progressedAt = started;
        }
    }

    private static final class CatalogWork {
        final CatalogKey key;
        final List<ActionId> selection;
        final Session session;
        Map<ActionId, Identity> identities = Map.of();
        long revision, started;
        boolean announced, expired, declared;

        CatalogWork(CatalogKey key, List<ActionId> selection, Session session, long started) {
            this.key = key;
            this.selection = selection;
            this.session = session;
            this.started = started;
        }
    }

    private final class Registration implements Provider {
        final String namespace;
        final long generation;
        final Map<ActionId, Compiled> profiles = new LinkedHashMap<>();
        final Set<ActionId> catalogIds = new HashSet<>();
        final Map<UUID, Map<UUID, PackState>> packs = new HashMap<>();
        boolean closed;

        Registration(String namespace, long generation) {
            this.namespace = namespace;
            this.generation = generation;
        }

        @Override public long generation() { return generation; }

        @Override public void publish(Profile profile) {
            check();
            if (!owned(profile.id()) || catalogIds.contains(profile.id())) throw new IllegalArgumentException("Profile namespace or catalog ID");
            Compiled previous = profiles.get(profile.id());
            if (previous != null && profile.revision() <= previous.profile().revision())
                throw new IllegalArgumentException("Stale resource profile revision");
            if (previous == null && profiles.size() >= MAX_PROFILES)
                throw new IllegalStateException("Profile limit for provider");
            Compiled compiled = compile(profile, namespace);
            admitArchives(previous, compiled);
            profiles.put(profile.id(), compiled);
            var replacing = work.values().stream()
                    .filter(current -> current.key.owner() == this && current.key.profile().equals(profile.id()))
                    .toList();
            for (var current : replacing) {
                UUID viewer = current.key.viewer();
                var session = sessions.apply(viewer);
                if (session != null && session.active()) start(current.key, compiled, session);
                retire(current);
            }
        }

        @Override public Status prepare(UUID viewer, ActionId profile) {
            check();
            var current = profiles.get(profile);
            var session = sessions.apply(viewer);
            Status inactive = inactive(profile, current, session);
            if (inactive != null) return inactive;
            var key = new Key(this, viewer, profile);
            var preparing = work.get(key);
            if (preparing == null || !preparing.session.sameConnection(session)) {
                if (preparing == null && work.size() >= MAX_PENDING)
                    return statusOf(this, profile, current, session, Stage.FALLBACK, Map.of());
                if (preparing != null) retire(preparing);
                preparing = start(key, current, session);
            }
            return inspect(preparing);
        }

        @Override public void release(UUID viewer, ActionId profile) {
            check();
            var current = work.get(new Key(this, viewer, profile));
            if (current != null) retire(current);
        }

        @Override public void withdraw(ActionId profile) {
            check();
            if (profiles.remove(profile) != null)
                discard(key -> key.owner() == this && key.profile().equals(profile));
        }

        @Override public Status status(UUID viewer, ActionId profile) {
            check();
            var current = profiles.get(profile);
            var session = sessions.apply(viewer);
            Status inactive = inactive(profile, current, session);
            if (inactive != null) return inactive;
            var preparing = work.get(new Key(this, viewer, profile));
            if (preparing == null || !preparing.session.sameConnection(session))
                return statusOf(this, profile, current, session, Stage.PREPARING, Map.of());
            return inspect(preparing);
        }

        private Status inactive(ActionId id, Compiled current, Session session) {
            if (session == null || !session.active())
                return statusOf(this, id, current, session, Stage.FALLBACK, Map.of());
            return current == null ? statusOf(this, id, null, session, Stage.COLLECTING, Map.of()) : null;
        }

        @Override public void packOffered(UUID viewer, OrdinaryPack pack) {
            check();
            Session session = sessions.apply(viewer);
            if (session == null) return;
            var offers = packs.computeIfAbsent(viewer, ignored -> new HashMap<>());
            var previous = offers.get(pack.uuid());
            if (previous != null && previous.session().sameConnection(session)
                    && previous.state() == ItemState.WAITING && !previous.offer().equals(pack))
                throw new IllegalStateException("Cannot replace a pending vanilla pack with the same UUID");
            if (previous == null && offers.size() >= 32) throw new IllegalStateException("Provider pack limit");
            offers.put(pack.uuid(), new PackState(session, pack, ItemState.WAITING));
        }

        @Override public void packResult(UUID viewer, OrdinaryPack pack, boolean applied) {
            check();
            var offers = packs.get(viewer);
            if (offers == null) return;
            var previous = offers.get(pack.uuid());
            if (previous == null || !previous.session().sameConnection(sessions.apply(viewer))
                    || !previous.offer().equals(pack)) return;
            offers.put(pack.uuid(), new PackState(previous.session(), pack, applied ? ItemState.READY : ItemState.REJECTED));
        }

        @Override public CatalogStatus selectCatalog(UUID viewer, ActionId id, List<ActionId> profiles) {
            check();
            if (!owned(id) || this.profiles.containsKey(id)) throw new IllegalArgumentException("Session catalog ID");
            var selected = profiles.stream().sorted().distinct().toList();
            if (selected.isEmpty() || selected.size() != profiles.size() || selected.size() > MAX_CATALOG_COMPONENTS
                    || selected.contains(id)) throw new IllegalArgumentException("Session catalog components");
            var session = sessions.apply(viewer);
            var key = new CatalogKey(this, viewer, id);
            if (session == null || !session.active())
                return emptyCatalog(key, session, Stage.FALLBACK, CatalogFailure.INACTIVE_SESSION);
            if (!catalogIds.contains(id) && catalogIds.size() >= MAX_PROFILES)
                throw new IllegalStateException("Session catalog limit for provider");
            var current = catalogs.get(key);
            if (current == null || !current.session.sameConnection(session) || !current.selection.equals(selected)) {
                if (current == null && catalogs.size() >= MAX_PENDING)
                    return emptyCatalog(key, session, Stage.FALLBACK, CatalogFailure.CAPACITY);
                if (current != null) retireCatalog(current);
                current = new CatalogWork(key, selected, session, now.getAsLong());
                catalogs.put(key, current);
                pendingCatalogs.addLast(current);
                catalogIds.add(id);
            }
            return inspectCatalog(current, true);
        }

        @Override public CatalogStatus catalogStatus(UUID viewer, ActionId id) {
            check();
            var key = new CatalogKey(this, viewer, id);
            var session = sessions.apply(viewer);
            if (session == null || !session.active())
                return emptyCatalog(key, session, Stage.FALLBACK, CatalogFailure.INACTIVE_SESSION);
            var current = catalogs.get(key);
            return current == null || !current.session.sameConnection(session)
                    ? emptyCatalog(key, session, Stage.COLLECTING, CatalogFailure.NONE) : inspectCatalog(current, true);
        }

        @Override public void releaseCatalog(UUID viewer, ActionId id) {
            check();
            var current = catalogs.get(new CatalogKey(this, viewer, id));
            if (current != null) retireCatalog(current);
        }

        @Override public void close() {
            thread();
            if (closed) return;
            closed = true;
            providers.remove(namespace, this);
            discard(key -> key.owner() == this);
            for (var current : List.copyOf(catalogs.values()))
                if (current.key.owner() == this) retireCatalog(current);
            packs.clear();
            profiles.clear();
        }

        private boolean owned(ActionId id) { return id.value().startsWith(namespace + ":"); }

        private void check() {
            thread();
            if (closed) throw new IllegalStateException("Resource provider closed");
        }
    }

    private final Thread ownerThread = Thread.currentThread();
    private final Function<UUID, Session> sessions;
    private final ServerVisuals visuals;
    private final ServerWorldVisuals world;
    private final Supplier<ServerPhysics> physics;
    private final LongSupplier now;
    private final Consumer<RuntimeException> errors;
    private final Map<String, Registration> providers = new LinkedHashMap<>();
    private final Map<Key, Work> work = new LinkedHashMap<>();
    private final ArrayDeque<Work> pending = new ArrayDeque<>();
    private final Map<CatalogKey, CatalogWork> catalogs = new HashMap<>();
    private final ArrayDeque<CatalogWork> pendingCatalogs = new ArrayDeque<>();
    private final Set<Consumer<CatalogReady>> listeners = new LinkedHashSet<>();
    private long generation;
    private long catalogRevision;
    private long idleMillis = IDLE_MILLIS, watchdogMillis = WATCHDOG_MILLIS;

    ServerResourceProfiles(Function<UUID, Session> sessions, ServerVisuals visuals, ServerWorldVisuals world,
                           Supplier<ServerPhysics> physics, LongSupplier now, Consumer<RuntimeException> errors) {
        this.sessions = sessions;
        this.visuals = visuals;
        this.world = world;
        this.physics = physics;
        this.now = now;
        this.errors = errors;
    }

    @Override public Provider provider(String namespace) {
        thread();
        if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}"))
            throw new IllegalArgumentException("Resource provider namespace");
        if (providers.containsKey(namespace) || providers.size() >= MAX_PROVIDERS)
            throw new IllegalStateException("Resource provider already registered or limit reached");
        var registration = new Registration(namespace, ++generation);
        providers.put(namespace, registration);
        return registration;
    }

    @Override public boolean hasSessionCatalogs() { return true; }

    List<CatalogStatus> catalogDiagnostics(UUID viewer) {
        thread();
        var session = sessions.apply(viewer);
        if (session == null || !session.active()) return List.of();
        return catalogs.values().stream()
                .filter(item -> item.key.viewer().equals(viewer) && item.session.sameConnection(session))
                .sorted(java.util.Comparator.comparing(item -> item.key.id()))
                .limit(32).map(item -> inspectCatalog(item, true)).toList();
    }

    @Override public Subscription onReady(Consumer<CatalogReady> listener) {
        thread();
        if (listeners.size() >= 128) throw new IllegalStateException("Resource readiness listener limit");
        listeners.add(Objects.requireNonNull(listener));
        return () -> { thread(); listeners.remove(listener); };
    }

    void disconnect(UUID viewer) {
        thread();
        discard(key -> key.viewer().equals(viewer));
        for (var current : List.copyOf(catalogs.values()))
            if (current.key.viewer().equals(viewer)) retireCatalog(current);
        for (var registration : providers.values()) registration.packs.remove(viewer);
    }

    void configureTimeouts(long idleMillis, long watchdogMillis) {
        thread();
        if (idleMillis < 1_000 || watchdogMillis < idleMillis)
            throw new IllegalArgumentException("Invalid resource profile timeouts");
        this.idleMillis = idleMillis;
        this.watchdogMillis = watchdogMillis;
    }

    void tick() {
        thread();
        int count = Math.min(pending.size(), PROFILES_PER_TICK);
        for (int i = 0; i < count; i++) {
            var current = pending.pollFirst();
            if (current == null) break;
            if (work.get(current.key) != current) continue;
            Session session = sessions.apply(current.key.viewer());
            if (!current.session.sameConnection(session) || !session.active()) {
                retire(current);
                continue;
            }
            try {
                var state = inspect(current);
                if (state.stage() == Stage.PREPARING) request(current);
                if (state.stage() == Stage.READY && !current.announced) {
                    for (Entry entry : current.profile.preparation()) {
                        if (entry.artifact() instanceof VisualAsset asset) pin(current, asset);
                    }
                    retainCurrentBundles(current);
                    current.announced = true;
                    var event = new CatalogReady(current.key.viewer(), state.profile(), state.revision(),
                            state.ownerGeneration(), state.epoch(), state.backend());
                    for (var listener : List.copyOf(listeners)) {
                        if (work.get(current.key) != current) break;
                        try { listener.accept(event); }
                        catch (RuntimeException error) { errors.accept(error); }
                    }
                } else if (state.stage() != Stage.READY) current.announced = false;
                if (state.stage() == Stage.FALLBACK) releasePins(current);
            } finally {
                if (work.get(current.key) == current && !current.expired) pending.addLast(current);
            }
        }
        tickCatalogs();
    }

    private void tickCatalogs() {
        int count = Math.min(pendingCatalogs.size(), PROFILES_PER_TICK);
        for (int i = 0; i < count; i++) {
            var current = pendingCatalogs.pollFirst();
            if (current == null) break;
            var session = sessions.apply(current.key.viewer());
            if (!current.session.sameConnection(session) || !session.active()) {
                retireCatalog(current);
                continue;
            }
            var state = inspectCatalog(current, false);
            if (state.stage() == Stage.READY && !current.announced) state = inspectCatalog(current, true);
            if (state.stage() == Stage.READY && !current.announced) {
                current.announced = true;
                var event = new CatalogReady(current.key.viewer(), state.catalog(), state.revision(),
                        state.ownerGeneration(), state.epoch(), state.backend());
                for (var listener : List.copyOf(listeners)) {
                    if (catalogs.get(current.key) != current) break;
                    try { listener.accept(event); }
                    catch (RuntimeException error) { errors.accept(error); }
                }
            }
            if (catalogs.get(current.key) == current) pendingCatalogs.addLast(current);
        }
    }

    private CatalogStatus inspectCatalog(CatalogWork current, boolean fresh) {
        var identities = new HashMap<ActionId, Identity>();
        var components = new LinkedHashMap<ActionId, Component>();
        boolean collecting = false, preparing = false, rejected = false;
        for (ActionId id : current.selection) {
            var owner = providers.get(id.value().substring(0, id.value().indexOf(':')));
            var profile = owner == null ? null : owner.profiles.get(id);
            long revision = profile == null ? 0 : profile.profile().revision();
            long ownerGeneration = owner == null ? 0 : owner.generation;
            var request = profile == null ? null : work.get(new Key(owner, current.key.viewer(), id));
            Stage stage = profile == null ? Stage.COLLECTING : Stage.PREPARING;
            if (request != null && request.session.sameConnection(current.session)) {
                stage = fresh ? inspect(request).stage() : request.stage;
                if (stage == Stage.READY && !request.announced) stage = Stage.PREPARING;
            }
            identities.put(id, new Identity(revision, ownerGeneration));
            components.put(id, new Component(revision, ownerGeneration, stage));
            collecting |= stage == Stage.COLLECTING;
            preparing |= stage == Stage.PREPARING;
            rejected |= stage == Stage.FALLBACK;
        }
        long at = now.getAsLong();
        if (!current.identities.equals(identities)) {
            // Late initial declarations stay under the original watchdog. A replacement of a
            // previously sealed manifest is a new revision with its own deadline.
            if (current.declared) {
                current.started = at;
                current.expired = false;
            }
            current.identities = Map.copyOf(identities);
            current.revision = ++catalogRevision;
            current.declared = !collecting;
            current.announced = false;
        }
        if (current.announced && (collecting || preparing || rejected)) current.started = at;
        if (!current.announced && at - current.started >= watchdogMillis) current.expired = true;
        var stage = current.expired || rejected ? Stage.FALLBACK
                : collecting ? Stage.COLLECTING : preparing ? Stage.PREPARING : Stage.READY;
        if (stage != Stage.READY) current.announced = false;
        var failure = current.expired ? CatalogFailure.WATCHDOG
                : rejected ? CatalogFailure.COMPONENT_FALLBACK : CatalogFailure.NONE;
        return new CatalogStatus(current.key.id(), current.revision, current.key.owner().generation,
                current.session.epoch(), current.session.backend(), stage, failure, components);
    }

    private static CatalogStatus emptyCatalog(CatalogKey key, Session session, Stage stage, CatalogFailure failure) {
        return new CatalogStatus(key.id(), 0, key.owner().generation, session == null ? 0 : session.epoch(),
                session == null ? "" : session.backend(), stage, failure, Map.of());
    }

    private void retireCatalog(CatalogWork work) {
        catalogs.remove(work.key, work);
        pendingCatalogs.remove(work);
    }

    private void request(Work work) {
        var entries = work.profile.preparation();
        int count = Math.min(REQUESTS_PER_PROFILE, entries.size());
        for (int i = 0; i < count; i++) {
            var entry = entries.get(work.cursor);
            work.cursor = (work.cursor + 1) % entries.size();
            UUID viewer = work.key.viewer();
            // Independent preparation must proceed while native or other dependencies are waiting.
            var state = raw(work, entry);
            if (entry.artifact() instanceof Bundle bundle && state != ItemState.REJECTED)
                visuals.claimProfileBundle(viewer, work.session.epoch(), bundle.namespace(), bundle.archive(), work);
            if (state == ItemState.READY && entry.artifact() instanceof VisualAsset asset) pin(work, asset);
            if (state != ItemState.WAITING) continue;
            switch (entry.artifact()) {
                case Bundle ignored -> { }
                case VisualAsset asset -> {
                    if (visuals.prepareProfileAsset(viewer, work.session.epoch(), asset.asset(), asset.sha256())) pin(work, asset);
                }
                case Program program -> world.prepareProfileProgram(viewer, program.program(), program.sha256());
                case Module module -> {
                    var service = physics.get();
                    if (service != null) service.prepareProfileModule(viewer, module);
                }
                case OrdinaryPack ignored -> { }
                case AudioBank ignored -> { }
            }
        }
    }

    private Status inspect(Work work) {
        var states = new LinkedHashMap<ActionId, ItemState>();
        long at = now.getAsLong();
        if (!work.wasReady && (at - work.started >= watchdogMillis || at - work.progressedAt >= idleMillis))
            work.expired = true;
        boolean ready = true, rejected = false, progressed = false;
        for (Entry entry : work.profile.order()) {
            ItemState state = raw(work, entry);
            boolean required = work.profile.required().contains(entry.id());
            if (required && !work.expired) {
                if (state == ItemState.READY) progressed |= work.readyEntries.add(entry.id());
                if (entry.artifact() instanceof Bundle bundle) {
                    long bytes = visuals.profileBundleProgress(work.key.viewer(), bundle.namespace(), bundle.archive().hash());
                    if (bytes > work.transferred.getOrDefault(entry.id(), 0L)) {
                        work.transferred.put(entry.id(), bytes);
                        progressed = true;
                    }
                }
            }
            for (ActionId dependency : entry.dependencies()) {
                ItemState preceding = states.get(dependency);
                if (preceding == ItemState.REJECTED) state = ItemState.REJECTED;
                else if (preceding != ItemState.READY && state == ItemState.READY) state = ItemState.WAITING;
            }
            states.put(entry.id(), state);
            if (required) {
                ready &= state == ItemState.READY;
                rejected |= state == ItemState.REJECTED;
            }
        }
        if (!work.expired) {
            if (work.wasReady && !ready) work.progressedAt = work.started = at;
            if (progressed) work.progressedAt = at;
            work.wasReady = ready;
        }
        work.stage = work.expired || rejected ? Stage.FALLBACK : ready ? Stage.READY : Stage.PREPARING;
        return statusOf(work.key.owner(), work.key.profile(), work.profile, work.session, work.stage, states);
    }

    private ItemState raw(Work work, Entry entry) {
        UUID viewer = work.key.viewer();
        return switch (entry.artifact()) {
            case OrdinaryPack pack -> {
                var state = work.key.owner().packs.getOrDefault(viewer, Map.of()).get(pack.uuid());
                yield state != null && state.session().sameConnection(work.session) && state.offer().equals(pack)
                        ? state.state() : ItemState.WAITING;
            }
            case Bundle bundle -> visuals.profileBundleState(viewer, bundle.namespace(), bundle.archive().hash());
            case VisualAsset asset -> visuals.profileAssetState(viewer, asset.asset(), asset.sha256());
            case Program program -> world.profileProgramState(viewer, program.program(), program.sha256());
            case Module module -> {
                var service = physics.get();
                yield service == null ? ItemState.REJECTED : service.profileModuleState(viewer, module);
            }
            case AudioBank bank -> visuals.profileAudioState(viewer, bank.namespace(), bank.sha256());
        };
    }

    private static Status statusOf(Registration owner, ActionId id, Compiled profile, Session session,
                                   Stage stage, Map<ActionId, ItemState> entries) {
        return new Status(id, profile == null ? 0 : profile.profile().revision(), owner.generation,
                session == null ? 0 : session.epoch(), session == null ? "" : session.backend(), stage, entries);
    }

    private void discard(java.util.function.Predicate<Key> filter) {
        for (var current : List.copyOf(work.values()))
            if (filter.test(current.key)) retire(current);
    }

    private Work start(Key key, Compiled profile, Session session) {
        var next = new Work(key, profile, session, now.getAsLong());
        work.put(key, next);
        pending.addLast(next);
        retainCurrentBundles(next);
        return next;
    }

    private void retainCurrentBundles(Work work) {
        for (Entry entry : work.profile.preparation())
            if (entry.artifact() instanceof Bundle bundle)
                visuals.claimExistingProfileBundle(work.key.viewer(), work.session.epoch(),
                        bundle.namespace(), bundle.archive().hash(), work);
    }

    private void retire(Work work) {
        this.work.remove(work.key, work);
        pending.remove(work);
        releasePins(work);
        for (Entry entry : work.profile.preparation())
            if (entry.artifact() instanceof Bundle bundle)
                visuals.releaseProfileBundle(work.key.viewer(), work.session.epoch(),
                        bundle.namespace(), bundle.archive().hash(), work);
    }

    private void pin(Work work, VisualAsset asset) {
        if (!work.pinned.contains(asset.asset()) && visuals.pinProfileAsset(work.key.viewer(), work.session.epoch(), asset.asset()))
            work.pinned.add(asset.asset());
    }

    private void releasePins(Work work) {
        for (ActionId asset : work.pinned) visuals.unpinProfileAsset(work.key.viewer(), work.session.epoch(), asset);
        work.pinned.clear();
    }

    private void admitArchives(Compiled replaced, Compiled incoming) {
        var archiveSizes = new HashMap<String, Integer>();
        var identities = new HashMap<String, String>();
        for (var registration : providers.values())
            for (var existing : registration.profiles.values())
                if (existing != replaced) collectArchives(existing, archiveSizes, identities);
        collectArchives(incoming, archiveSizes, identities);
        if (archiveSizes.values().stream().mapToLong(Integer::longValue).sum() > MAX_REGISTERED_ARCHIVES)
            throw new IllegalStateException("Resource profile archive budget");
    }

    private static void collectArchives(Compiled profile, Map<String, Integer> sizes, Map<String, String> identities) {
        for (var entry : profile.order()) {
            if (!(entry.artifact() instanceof Bundle bundle)) continue;
            String hash = bundle.archive().hash();
            String previous = identities.putIfAbsent(bundle.namespace(), hash);
            if (previous != null && !previous.equals(hash))
                throw new IllegalArgumentException("Conflicting bundle revisions for " + bundle.namespace());
            sizes.putIfAbsent(hash, bundle.archive().size());
        }
    }

    private static Compiled compile(Profile profile, String namespace) {
        var entries = new LinkedHashMap<ActionId, Entry>();
        long cpu = 0, gpu = 0;
        for (Entry entry : profile.entries()) {
            if (!entry.id().value().startsWith(namespace + ":") || entries.putIfAbsent(entry.id(), entry) != null)
                throw new IllegalArgumentException("Resource graph requires unique owned IDs");
            if (entry.cpuBytes() > MAX_ESTIMATED_CPU - cpu || entry.gpuBytes() > MAX_ESTIMATED_GPU - gpu)
                throw new IllegalArgumentException("Resource profile estimated residency budget");
            cpu += entry.cpuBytes();
            gpu += entry.gpuBytes();
        }

        var consumers = new HashMap<ActionId, List<ActionId>>();
        var remaining = new HashMap<ActionId, Integer>();
        var roots = new ArrayDeque<ActionId>();
        var required = new HashSet<ActionId>();
        for (Entry entry : entries.values()) {
            if (entry.required()) required.add(entry.id());
            var dependencies = new HashSet<>(entry.dependencies());
            if (dependencies.size() != entry.dependencies().size() || !entries.keySet().containsAll(dependencies))
                throw new IllegalArgumentException("Resource graph has absent or repeated dependencies");
            remaining.put(entry.id(), dependencies.size());
            if (dependencies.isEmpty()) roots.add(entry.id());
            for (var dependency : entry.dependencies())
                consumers.computeIfAbsent(dependency, ignored -> new ArrayList<>()).add(entry.id());
        }
        if (required.isEmpty()) throw new IllegalArgumentException("Resource profile has no required path");
        var order = new ArrayList<Entry>(entries.size());
        while (!roots.isEmpty()) {
            ActionId entry = roots.removeFirst();
            order.add(entries.get(entry));
            for (ActionId consumer : consumers.getOrDefault(entry, List.of()))
                if (remaining.merge(consumer, -1, Integer::sum) == 0) roots.addLast(consumer);
        }
        if (order.size() != entries.size()) throw new IllegalArgumentException("Cyclic resource graph");
        for (Entry entry : order.reversed())
            if (required.contains(entry.id())) required.addAll(entry.dependencies());
        return new Compiled(profile, List.copyOf(order), Set.copyOf(required),
                order.stream().filter(entry -> required.contains(entry.id()) && !(entry.artifact() instanceof OrdinaryPack
                        || entry.artifact() instanceof AudioBank)).toList());
    }

    private void thread() {
        if (Thread.currentThread() != ownerThread) throw new IllegalStateException("Resource profile owner thread");
    }
}
