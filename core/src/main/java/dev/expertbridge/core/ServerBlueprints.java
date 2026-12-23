package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Blueprints;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** Maps owned blueprint views onto the existing world renderer and transport. */
public final class ServerBlueprints implements Blueprints, AutoCloseable {
    private static final int LEASE_MILLIS = 5000;
    private static final int MAX_VIEWS = 256;
    private static final int MAX_VIEWS_PER_VIEWER = 16;

    private record Registration(Owned owner, Definition definition, ContentRegistry.Entry entry) {}

    private final Thread thread = Thread.currentThread();
    private final WorldVisuals renderer;
    private final ServerContentRegistry registry;
    private final Predicate<String> ownerEnabled;
    private final Function<UUID, String> dimension;
    private final Map<String, Owned> owners = new HashMap<>();
    private final Map<ActionId, Registration> definitions = new HashMap<>();
    private final Map<UUID, Shown> views = new HashMap<>();
    private final Set<Shown> forming = new HashSet<>();
    private boolean closed;

    public ServerBlueprints(WorldVisuals renderer, Predicate<String> ownerEnabled, Function<UUID, String> dimension) {
        this(renderer, ownerEnabled, dimension, new ServerContentRegistry());
    }

    public ServerBlueprints(WorldVisuals renderer, Predicate<String> ownerEnabled, Function<UUID, String> dimension,
                            ServerContentRegistry registry) {
        this.renderer = Objects.requireNonNull(renderer);
        this.registry = Objects.requireNonNull(registry);
        this.ownerEnabled = Objects.requireNonNull(ownerEnabled);
        this.dimension = Objects.requireNonNull(dimension);
    }

    @Override
    public Owner owner(String pluginName) {
        checkThread();
        Objects.requireNonNull(pluginName);
        if (closed || !ownerEnabled.test(pluginName))
            throw new IllegalStateException("Blueprint owner is unavailable: " + pluginName);
        return owners.computeIfAbsent(pluginName.toLowerCase(Locale.ROOT), Owned::new);
    }

    @Override
    public Collection<Definition> definitions() {
        checkThread();
        return definitions.values().stream().map(Registration::definition).toList();
    }

    public void release(String pluginName) {
        checkThread();
        var owner = owners.get(pluginName.toLowerCase(Locale.ROOT));
        if (owner != null) owner.close();
    }

    public void refresh() {
        checkThread();
        for (var view : List.copyOf(views.values())) {
            if (!visible(view.viewer, view.placement) || !renderer.lease(view.viewer, List.of(view.scope), LEASE_MILLIS)) {
                view.close();
            }
        }
    }

    public void advanceFormations() {
        checkThread();
        long tickMillis = renderer.serverTickMillis();
        for (var view : List.copyOf(forming)) view.advanceFormation(tickMillis);
    }

    @Override
    public void close() {
        checkThread();
        closed = true;
        List.copyOf(owners.values()).forEach(Owned::close);
    }

    private boolean visible(UUID viewer, Placement placement) {
        return placement.dimension().equals(dimension.apply(viewer)) && renderer.ready(viewer);
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }

    private final class Owned implements Owner {
        private final String key;

        private Owned(String key) { this.key = key; }

        @Override
        public void register(Definition definition) {
            active();
            Objects.requireNonNull(definition);
            var previous = definitions.get(definition.id());
            if (previous == null && definitions.size() >= 256)
                throw new IllegalStateException("Blueprint definition capacity reached");
            var entry = registry.register(definition.id(), key, ContentRegistry.Kind.BLUEPRINT, definition.revision());
            definitions.put(definition.id(), new Registration(this, definition, entry));
        }

        @Override
        public boolean unregister(ActionId id) {
            active();
            var registered = definitions.get(id);
            if (registered == null || registered.owner != this) return false;
            definitions.remove(id);
            registry.remove(registered.entry);
            closeViews(id);
            return true;
        }

        @Override
        public Optional<View> open(UUID viewer, ActionId id, Placement placement, Map<Offset, Status> status) {
            return open(viewer, id, placement, status, 0);
        }

        @Override
        public Optional<View> open(UUID viewer, ActionId id, Placement placement, Map<Offset, Status> status,
                                   int ticksPerLayer) {
            active();
            Objects.requireNonNull(viewer);
            Objects.requireNonNull(placement);
            if (ticksPerLayer < 0 || ticksPerLayer > 1200)
                throw new IllegalArgumentException("Invalid blueprint layer interval");
            var registered = definitions.get(id);
            if (registered == null || registered.owner != this)
                throw new IllegalArgumentException("Unknown owned blueprint: " + id);
            var snapshot = Map.copyOf(status);
            if (!snapshot.keySet().equals(registered.definition.cells()))
                throw new IllegalArgumentException("Expected a status for every blueprint cell");
            if (!visible(viewer, placement)
                    || views.size() >= MAX_VIEWS
                    || views.values().stream().filter(view -> view.viewer.equals(viewer)).count() >= MAX_VIEWS_PER_VIEWER)
                return Optional.empty();
            var view = new Shown(this, viewer, registered.definition, placement, snapshot, ticksPerLayer);
            if (!view.snapshot(placement)) return Optional.empty();
            views.put(view.scope, view);
            if (view.revealedLayers < view.layers.size()) forming.add(view);
            return Optional.of(view);
        }

        @Override
        public void close() {
            checkThread();
            if (!owners.remove(key, this)) return;
            definitions.values().removeIf(registered -> {
                if (registered.owner != this) return false;
                registry.remove(registered.entry);
                return true;
            });
            closeViews(null);
        }

        private void closeViews(ActionId id) {
            for (var view : List.copyOf(views.values())) {
                if (view.owner == this && (id == null || view.definition.id().equals(id))) view.close();
            }
        }

        private void active() {
            checkThread();
            if (owners.get(key) != this) throw new IllegalStateException("Blueprint owner is closed");
        }
    }

    private final class Shown implements View {
        private final Owned owner;
        private final UUID viewer;
        private final UUID scope = UUID.randomUUID();
        private final Definition definition;
        private final Map<Offset, UUID> cells = new HashMap<>();
        private final Map<Port, UUID> ports = new HashMap<>();
        private final Map<Offset, Status> status;
        private final List<Integer> layers;
        private final long formedSinceMillis;
        private final long millisPerLayer;
        private Placement placement;
        private Map<Status, WorldVisuals.DisplayTemplate> palette;
        private int revealedLayers;
        private long revision = 1;
        private long frameTick;

        private Shown(Owned owner, UUID viewer, Definition definition, Placement placement, Map<Offset, Status> status,
                      int ticksPerLayer) {
            this.owner = owner;
            this.viewer = viewer;
            this.definition = definition;
            this.placement = placement;
            this.status = new HashMap<>(status);
            palette = definition.palette();
            layers = status.keySet().stream().map(Offset::y).distinct().sorted().toList();
            formedSinceMillis = renderer.serverTickMillis();
            millisPerLayer = ticksPerLayer * 50L;
            revealedLayers = ticksPerLayer == 0 || placement.layer().isPresent() ? layers.size() : 1;
            definition.cells().forEach(cell -> cells.put(cell, UUID.randomUUID()));
            definition.ports().forEach(port -> ports.put(port, UUID.randomUUID()));
        }

        @Override
        public long revision() {
            checkThread();
            return revision;
        }

        @Override
        public boolean update(long expectedRevision, Map<Offset, Status> changes) {
            checkThread();
            if (!current(expectedRevision)) return false;
            var patch = Map.copyOf(changes);
            if (!cells.keySet().containsAll(patch.keySet()))
                throw new IllegalArgumentException("Unknown blueprint cell");
            var updates = new ArrayList<WorldVisuals.Display>();
            boolean changed = false;
            for (var entry : patch.entrySet()) {
                var cell = entry.getKey();
                if (status.get(cell) != entry.getValue()) {
                    changed = true;
                    if (shows(placement, cell, revealedLayers)) updates.add(cell(placement, cell, entry.getValue(), palette));
                }
            }
            if (!changed) return true;
            long next = Math.incrementExact(revision);
            if (!updates.isEmpty() && !send(placement, false, updates)) return false;
            status.putAll(patch);
            revision = next;
            return true;
        }

        @Override
        public boolean place(long expectedRevision, Placement nextPlacement) {
            checkThread();
            Objects.requireNonNull(nextPlacement);
            if (!current(expectedRevision) || !placement.dimension().equals(nextPlacement.dimension())) return false;
            if (placement.equals(nextPlacement)) return true;
            long next = Math.incrementExact(revision);
            if (!snapshot(nextPlacement)) return false;
            placement = nextPlacement;
            revision = next;
            return true;
        }

        @Override
        public boolean setAppearance(long expectedRevision, Optional<String> appearance) {
            checkThread();
            Objects.requireNonNull(appearance);
            if (!current(expectedRevision)) return false;
            var nextPalette = appearance.isPresent() ? definition.appearances().get(appearance.get()) : definition.palette();
            if (nextPalette == null) throw new IllegalArgumentException("Unknown blueprint appearance: " + appearance.get());
            if (palette == nextPalette) return true;
            var updates = new ArrayList<WorldVisuals.Display>();
            status.forEach((offset, mark) -> {
                if (shows(placement, offset, revealedLayers))
                    updates.add(cell(placement, offset, mark, nextPalette));
            });
            long next = Math.incrementExact(revision);
            if (!updates.isEmpty() && !send(placement, false, updates)) return false;
            palette = nextPalette;
            revision = next;
            return true;
        }

        @Override
        public void close() {
            checkThread();
            forming.remove(this);
            if (views.remove(scope, this)) renderer.clear(viewer, scope);
        }

        private boolean current(long expectedRevision) {
            return views.get(scope) == this && revision == expectedRevision && visible(viewer, placement);
        }

        private boolean snapshot(Placement placement) {
            return send(placement, true, displays(placement,
                    offset -> shows(placement, offset, revealedLayers)));
        }

        private void advanceFormation(long tickMillis) {
            if (!visible(viewer, placement)) {
                close();
                return;
            }
            int next = (int) Math.min(layers.size(), 1 + Math.max(0, tickMillis - formedSinceMillis) / millisPerLayer);
            if (next <= revealedLayers) return;
            if (placement.layer().isEmpty()) {
                var additions = displays(placement, offset -> offset.y() > layers.get(revealedLayers - 1)
                        && offset.y() <= layers.get(next - 1));
                if (!send(placement, false, additions)) return;
            }
            revealedLayers = next;
            if (next == layers.size()) forming.remove(this);
        }

        private boolean shows(Placement placement, Offset offset, int layerCount) {
            return placement.layer().isPresent() ? placement.shows(offset) : offset.y() <= layers.get(layerCount - 1);
        }

        private List<WorldVisuals.Display> displays(Placement placement, Predicate<Offset> include) {
            var displays = new ArrayList<WorldVisuals.Display>();
            status.forEach((offset, mark) -> {
                if (include.test(offset)) displays.add(cell(placement, offset, mark, palette));
            });
            ports.forEach((port, id) -> {
                if (include.test(port.cell())) {
                    var position = position(placement, port.cell());
                    displays.add(new WorldVisuals.Display(id, definition.portPalette().get(port.kind()),
                            new Visuals.Vec(position.x() + .5, position.y() + .5, position.z() + .5),
                            port.face().yaw(placement.rotation()), port.face().pitch(), false));
                }
            });
            return displays;
        }

        private boolean send(Placement placement, boolean replace, List<WorldVisuals.Display> displays) {
            long next = Math.incrementExact(frameTick);
            if (!renderer.submit(viewer, new WorldVisuals.Frame(scope, 1, next,
                    placement.dimension(), replace, List.of(), displays, List.of(), LEASE_MILLIS))) return false;
            frameTick = next;
            return true;
        }

        private WorldVisuals.Display cell(Placement placement, Offset offset, Status mark,
                                         Map<Status, WorldVisuals.DisplayTemplate> palette) {
            return new WorldVisuals.Display(cells.get(offset), palette.get(mark),
                    position(placement, offset), 0, 0, false);
        }

        private Visuals.Vec position(Placement placement, Offset offset) {
            var rotated = placement.rotation().rotate(offset);
            return new Visuals.Vec(placement.x() + (double) rotated.x(),
                    placement.y() + (double) rotated.y(), placement.z() + (double) rotated.z());
        }
    }
}
