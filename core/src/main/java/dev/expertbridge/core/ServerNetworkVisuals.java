package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.NetworkVisuals;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ServerNetworkVisuals implements NetworkVisuals, AutoCloseable {
    private static final int MAX_NETWORKS = 32;
    private static final int MAX_VIEWS = 256;
    private static final int MAX_ENTRIES = 192;
    private static final int LEASE_MILLIS = 15_000;

    private final Thread thread = Thread.currentThread();
    private final WorldVisuals renderer;
    private final ServerContentRegistry registry;
    private final Predicate<String> ownerEnabled;
    private final Function<UUID, String> dimension;
    private final Set<Owned> networks = new HashSet<>();
    private final Set<Shown> views = new HashSet<>();
    private final Map<UUID, Shown> scopes = new HashMap<>();
    private final Subscription failures;
    private boolean closed;

    public ServerNetworkVisuals(WorldVisuals renderer, Predicate<String> ownerEnabled, Function<UUID, String> dimension) {
        this(renderer, ownerEnabled, dimension, new ServerContentRegistry());
    }

    public ServerNetworkVisuals(WorldVisuals renderer, Predicate<String> ownerEnabled, Function<UUID, String> dimension,
                                ServerContentRegistry registry) {
        this.renderer = Objects.requireNonNull(renderer);
        this.registry = Objects.requireNonNull(registry);
        this.ownerEnabled = Objects.requireNonNull(ownerEnabled);
        this.dimension = Objects.requireNonNull(dimension);
        failures = renderer.onFailure(this::failed);
    }

    @Override
    public Network create(String pluginName, Style style) {
        return create(pluginName, new ActionId("expertbridge:network/" + UUID.randomUUID()), 1, style);
    }

    @Override
    public Network create(String pluginName, ActionId id, long revision, Style style) {
        checkThread();
        Objects.requireNonNull(pluginName);
        if (closed || !ownerEnabled.test(pluginName))
            throw new IllegalStateException("Network owner is unavailable: " + pluginName);
        if (networks.size() >= MAX_NETWORKS) throw new IllegalStateException("Network capacity reached");
        if (registry.find(id).isPresent()) throw new IllegalArgumentException("Conflicting content ID: " + id);
        var network = new Owned(pluginName, Objects.requireNonNull(style));
        try {
            network.entry = registry.register(id, pluginName, ContentRegistry.Kind.NETWORK, revision);
            networks.add(network);
            return network;
        } catch (RuntimeException error) {
            network.unregisterPrograms();
            throw error;
        }
    }

    public void release(String pluginName) {
        checkThread();
        for (var network : List.copyOf(networks)) {
            if (network.owner.equalsIgnoreCase(pluginName)) network.close();
        }
    }

    public void refresh() {
        checkThread();
        for (var view : List.copyOf(views)) {
            if (!view.network.ready(view.viewer, view.dimension)) view.close();
            else if (!view.entries.isEmpty()) {
                var ids = view.entries.values().stream().map(Entry::scope).sorted().toList();
                renderer.lease(view.viewer, ids, LEASE_MILLIS);
            }
        }
    }

    @Override
    public void close() {
        checkThread();
        if (closed) return;
        closed = true;
        List.copyOf(networks).forEach(Owned::close);
        failures.close();
    }

    private void failed(WorldVisuals.Failure failure) {
        var view = scopes.get(failure.scope());
        if (view == null || !view.viewer.equals(failure.viewer())) return;
        for (var iterator = view.entries.values().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            if (entry.scope.equals(failure.scope()) && entry.generation == failure.generation()) {
                iterator.remove();
                scopes.remove(entry.scope);
                return;
            }
        }
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }

    private final class Owned implements Network {
        private final String owner;
        private final Style style;
        private final ActionId energyProgram;
        private final ActionId cargoProgram;
        private final ActionId energyGroupProgram;
        private ContentRegistry.Entry entry;
        private final Map<Flow, Integer> offsets = new EnumMap<>(Flow.class);

        private Owned(String owner, Style style) {
            this.owner = owner;
            this.style = style;
            String prefix = "expertbridge:network/" + UUID.randomUUID();
            energyProgram = new ActionId(prefix + "/energy");
            cargoProgram = new ActionId(prefix + "/cargo");
            energyGroupProgram = new ActionId(prefix + "/energy-group");
            var palette = new ArrayList<WorldVisuals.DisplayTemplate>();
            for (var flow : Flow.values()) {
                offsets.put(flow, palette.size());
                palette.addAll(style.energy().get(flow));
            }
            if (!renderer.register(NetworkPrograms.energy(energyProgram, palette)))
                throw new IllegalStateException("Could not register energy visuals");
            if (!renderer.register(NetworkPrograms.cargo(cargoProgram, style.cargo()))) {
                renderer.unregister(energyProgram);
                throw new IllegalStateException("Could not register cargo visuals");
            }
            if (!renderer.register(NetworkPrograms.energyGroup(energyGroupProgram, palette))) {
                unregisterPrograms();
                throw new IllegalStateException("Could not register grouped energy visuals");
            }
        }

        @Override
        public boolean prepare(UUID viewer) {
            checkThread();
            if (!networks.contains(this)) return false;
            boolean energy = renderer.prepare(viewer, energyProgram);
            boolean cargo = renderer.prepare(viewer, cargoProgram);
            boolean groups = renderer.prepare(viewer, energyGroupProgram);
            return energy && cargo && groups;
        }

        @Override
        public boolean ready(UUID viewer, String world) {
            checkThread();
            return networks.contains(this) && world.equals(dimension.apply(viewer))
                    && renderer.ready(viewer, energyProgram) && renderer.ready(viewer, cargoProgram)
                    && renderer.ready(viewer, energyGroupProgram);
        }

        @Override
        public Optional<View> open(UUID viewer, String world) {
            checkThread();
            if (views.size() >= MAX_VIEWS || !ready(viewer, world)) return Optional.empty();
            var view = new Shown(this, viewer, world);
            views.add(view);
            return Optional.of(view);
        }

        @Override
        public void close() {
            checkThread();
            if (!networks.remove(this)) return;
            for (var view : List.copyOf(views)) {
                if (view.network == this) view.close();
            }
            registry.remove(entry);
            unregisterPrograms();
        }

        private void unregisterPrograms() {
            renderer.unregister(energyProgram);
            renderer.unregister(cargoProgram);
            renderer.unregister(energyGroupProgram);
        }
    }

    private record Entry(UUID scope, long generation, Object value) {}

    private final class Shown implements View {
        private final Owned network;
        private final UUID viewer;
        private final String dimension;
        private final Map<UUID, Entry> entries = new HashMap<>();

        private Shown(Owned network, UUID viewer, String dimension) {
            this.network = network;
            this.viewer = viewer;
            this.dimension = dimension;
        }

        @Override
        public boolean energy(UUID id, Energy edge) {
            checkThread();
            return put(id, edge, network.energyProgram, edge.from(), energyParameters(edge));
        }

        @Override
        public boolean energyGroup(UUID id, List<Energy> edges) {
            checkThread();
            var snapshot = List.copyOf(edges);
            if (snapshot.isEmpty() || snapshot.size() > MAX_ENERGY_GROUP_EDGES)
                throw new IllegalArgumentException("Energy group size");
            var anchor = snapshot.getFirst().from();
            var parameters = new ArrayList<Double>(snapshot.size() * NetworkPrograms.ENERGY_GROUP_PARAMETERS);
            for (var edge : snapshot) {
                parameters.addAll(List.of(edge.from().x() - anchor.x(), edge.from().y() - anchor.y(),
                        edge.from().z() - anchor.z()));
                parameters.addAll(energyParameters(edge));
                parameters.add(1d);
            }
            return put(id, snapshot, network.energyGroupProgram, anchor, parameters);
        }

        private List<Double> energyParameters(Energy edge) {
            if (edge.color() >= network.style.energy().get(edge.flow()).size())
                throw new IllegalArgumentException("Unknown energy color");
            boolean reverse = edge.flow() == Flow.REVERSE;
            double frequency = edge.pulsesPerSecond();
            if (edge.flow() == Flow.UNPOWERED || edge.flow() == Flow.WAITING) frequency = 0;
            var from = edge.from();
            var to = edge.to();
            return List.of(to.x() - from.x(), to.y() - from.y(), to.z() - from.z(),
                    (double) (network.offsets.get(edge.flow()) + edge.color()), edge.intensity(),
                    frequency, reverse ? 1d : 0d, reverse ? -1d : 1d);
        }

        @Override
        public boolean cargo(UUID id, Cargo item) {
            checkThread();
            validateCargo(id, item);
            return sendCargo(id, item);
        }

        @Override
        public Map<UUID, Boolean> cargo(Map<UUID, Cargo> items) {
            checkThread();
            if (items.size() > MAX_ENTRIES) throw new IllegalArgumentException("Cargo batch capacity reached");
            var batch = new LinkedHashMap<>(items);
            batch.forEach(this::validateCargo);
            var results = new LinkedHashMap<UUID, Boolean>();
            batch.forEach((id, item) -> results.put(id, sendCargo(id, item)));
            return Collections.unmodifiableMap(results);
        }

        private void validateCargo(UUID id, Cargo item) {
            Objects.requireNonNull(id);
            if (item.model() >= network.style.cargo().size()) throw new IllegalArgumentException("Unknown cargo model");
        }

        private boolean sendCargo(UUID id, Cargo item) {
            var route = item.route();
            var parameters = new ArrayList<>(List.of((double) item.model(), item.blocksPerSecond(), item.distance()));
            var delays = new ArrayList<Double>(route.size() - 1);
            double offset = 0;
            double elapsedDwell = 0;
            for (int i = 1; i < route.size(); i++) {
                int waypoint = i - 1;
                if (offset >= item.distance()) elapsedDwell += item.dwellTicks().getOrDefault(waypoint, 0) / 20d;
                delays.add(elapsedDwell);
                var previous = route.get(i - 1);
                var next = route.get(i);
                double dx = next.x() - previous.x(), dy = next.y() - previous.y(), dz = next.z() - previous.z();
                double length = Math.hypot(Math.hypot(dx, dy), dz);
                parameters.addAll(List.of(offset, length, dx, dy, dz));
                offset += length;
            }
            if (!item.dwellTicks().isEmpty()) {
                while (parameters.size() < NetworkPrograms.CARGO_DWELL_OFFSET) parameters.add(0d);
                parameters.addAll(delays);
            }
            return put(id, item, network.cargoProgram, route.getFirst(), parameters);
        }

        private boolean put(UUID id, Object value, ActionId program, Visuals.Vec anchor, List<Double> parameters) {
            Objects.requireNonNull(id);
            if (!views.contains(this) || !network.ready(viewer, dimension)) return false;
            var previous = entries.get(id);
            if (previous != null && previous.value.equals(value)) return true;
            if (previous == null && entries.size() >= MAX_ENTRIES) return false;
            UUID scope = previous == null ? UUID.randomUUID() : previous.scope;
            long generation = previous == null ? 1 : Math.incrementExact(previous.generation);
            var state = new WorldVisuals.State(scope, generation, program, dimension, anchor,
                    Visuals.Rotation.IDENTITY, 0, 1, WorldVisuals.Clock.SERVER_TICKS, 0, parameters, LEASE_MILLIS);
            if (!renderer.state(viewer, state)) return false;
            entries.put(id, new Entry(scope, generation, value));
            scopes.put(scope, this);
            return true;
        }

        @Override
        public void remove(UUID id) {
            checkThread();
            var previous = entries.remove(id);
            if (previous != null) {
                scopes.remove(previous.scope);
                renderer.stop(viewer, previous.scope);
            }
        }

        @Override
        public void close() {
            checkThread();
            if (!views.remove(this)) return;
            List.copyOf(entries.keySet()).forEach(this::remove);
        }
    }
}
