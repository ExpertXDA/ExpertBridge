package dev.expertbridge.core;

import dev.expertbridge.api.Cinematics;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/** Owns delivery and timed effects on the same thread that advances the backend tick. */
final class ServerCinematics implements Cinematics {
    private static final int MAX_RUNS = 64;
    private static final int MAX_OWNER_RUNS = 8;
    private final Thread thread = Thread.currentThread();
    private final Predicate<UUID> connected;
    private final BiConsumer<UUID, byte[]> send;
    private final LongSupplier tick;
    private final Consumer<RuntimeException> errors;
    private final Map<String, Registration> owners = new HashMap<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final Map<UUID, Execution> runs = new LinkedHashMap<>();
    private Function<UUID, String> dimension = ignored -> null;

    ServerCinematics(Predicate<UUID> connected, BiConsumer<UUID, byte[]> send, LongSupplier tick,
                     Consumer<RuntimeException> errors) {
        this.connected = connected;
        this.send = send;
        this.tick = tick;
        this.errors = errors;
    }

    void dimensions(Function<UUID, String> dimension) {
        thread();
        this.dimension = Objects.requireNonNull(dimension);
    }

    private static String ownerKey(String pluginName) {
        String key = pluginName.toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9._-]{1,64}")) throw new IllegalArgumentException("Invalid plugin name");
        return key;
    }

    @Override
    public Owner register(String pluginName) {
        thread();
        String key = ownerKey(pluginName);
        var owner = new Registration(key);
        if (owners.putIfAbsent(key, owner) != null) throw new IllegalStateException("Cinematic owner already registered");
        return owner;
    }

    void release(String pluginName) {
        thread();
        var owner = owners.get(ownerKey(pluginName));
        if (owner != null) owner.close();
    }

    @Override
    public boolean supported(UUID viewer) {
        thread();
        return viewers.containsKey(viewer) && connected.test(viewer);
    }

    void negotiate(UUID player, CinematicWire.Features features) {
        thread();
        var previous = viewers.get(player);
        if (features.version() != VERSION || !connected.test(player)) {
            disconnect(player);
            return;
        }
        if (previous != null && previous.epoch != features.epoch()) {
            disconnect(player);
            previous = null;
        }
        if (previous == null) {
            viewers.put(player, new Viewer(features.epoch(), features.optionalEnabled(), features.reducedMotion()));
        } else {
            previous.optionalEnabled = features.optionalEnabled();
            previous.reducedMotion = features.reducedMotion();
        }
    }

    void disconnect(UUID player) {
        thread();
        if (viewers.remove(player) == null) return;
        for (var run : List.copyOf(runs.values())) {
            var delivery = run.deliveries.remove(player);
            if (delivery != null) retire(run, player, delivery, false);
        }
    }

    void tick() {
        thread();
        if (runs.isEmpty()) return;
        long now = tick.getAsLong();
        var pulsed = new HashSet<UUID>();
        for (var run : List.copyOf(runs.values())) {
            if (!run.active()) continue;
            long elapsed = now - run.startTick();
            if (elapsed >= run.program.length()) {
                run.close();
                continue;
            }
            try {
                runEvents(run, elapsed);
                for (var entry : new ArrayList<>(run.deliveries.entrySet())) {
                    if (!run.active()) break;
                    updateViewer(run, entry.getKey(), entry.getValue(), (int) elapsed, now, pulsed);
                }
            } catch (RuntimeException failure) {
                run.close();
                errors.accept(failure);
            }
        }
    }

    private void runEvents(Execution run, long elapsed) {
        var events = run.program.events();
        while (run.active() && run.eventCursor < events.size() && events.get(run.eventCursor).at() <= elapsed)
            events.get(run.eventCursor++).action().accept(run.context);
    }

    private void updateViewer(Execution run, UUID player, Delivery delivery, int elapsed, long now, Set<UUID> pulsed) {
        if (run.deliveries.get(player) != delivery) return;
        var viewer = delivery.viewer;
        if (viewers.get(player) != viewer || !connected.test(player)
                || !run.program.dimension().equals(dimension.apply(player))) {
            run.deliveries.remove(player);
            retire(run, player, delivery, true);
            return;
        }
        if (run.program.optional() && !viewer.optionalEnabled) {
            retire(run, player, delivery, true);
            return;
        }
        if (!delivery.started && !run.program.cues().isEmpty()) {
            emit(player, new CinematicWire.Start(viewer.epoch, run.id(), run.startTick(),
                    run.program.dimension(), run.program.length(), run.program.optional(), run.program.cues()));
            delivery.started = true;
        }
        if (delivery.started && pulsed.add(player)) emit(player, new CinematicWire.Pulse(viewer.epoch, now));
        var tracks = run.program.tracks();
        if (delivery.reducedMotion != viewer.reducedMotion) {
            delivery.reducedMotion = viewer.reducedMotion;
            closeLeases(delivery);
        }
        // Close ended intervals before opening successors on the same tick.
        for (int i = 0; i < tracks.size(); i++) {
            var track = tracks.get(i);
            if (elapsed >= track.at() + track.length()) closeLease(delivery.leases.remove(i));
        }
        for (int i = 0; i < tracks.size() && run.active() && run.deliveries.get(player) == delivery; i++) {
            var track = tracks.get(i);
            if (elapsed < track.at() || elapsed >= track.at() + track.length() || delivery.leases.containsKey(i))
                continue;
            var lease = Objects.requireNonNull(track.effect().open(
                    new View(run.context, player, elapsed - track.at(), viewer.reducedMotion)));
            if (run.active() && run.deliveries.get(player) == delivery) delivery.leases.put(i, lease);
            else closeLease(lease);
        }
    }

    private void retire(Execution run, UUID player, Delivery delivery, boolean notify) {
        boolean started = delivery.started;
        delivery.started = false;
        closeLeases(delivery);
        if (started && notify && viewers.get(player) == delivery.viewer) {
            try { emit(player, new CinematicWire.Stop(delivery.viewer.epoch, run.id())); }
            catch (RuntimeException error) { errors.accept(error); }
        }
    }

    private void closeLeases(Delivery delivery) {
        var leases = List.copyOf(delivery.leases.values());
        delivery.leases.clear();
        for (var lease : leases) closeLease(lease);
    }

    private void closeLease(Lease lease) {
        if (lease == null) return;
        try { lease.close(); }
        catch (RuntimeException error) { errors.accept(error); }
    }

    private void emit(UUID viewer, CinematicWire.Message message) {
        send.accept(viewer, Wire.encode(new Wire.CinematicData(CinematicWire.encode(message))));
    }

    private void thread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Cinematics owning thread");
    }

    private final class Registration implements Owner {
        private final String key;
        private final Set<Execution> owned = new HashSet<>();

        private Registration(String key) { this.key = key; }

        @Override
        public Run play(Program program, Set<UUID> audience, int leadTicks) {
            thread();
            Objects.requireNonNull(program);
            if (owners.get(key) != this) throw new IllegalStateException("Closed cinematic owner");
            if (audience.isEmpty() || audience.size() > MAX_AUDIENCE || leadTicks < 2 || leadTicks > 100)
                throw new IllegalArgumentException("Invalid cinematic audience or lead time");
            if (runs.size() >= MAX_RUNS || owned.size() >= MAX_OWNER_RUNS)
                throw new IllegalStateException("Cinematic run budget");
            var run = new Execution(this, new Context(UUID.randomUUID(), tick.getAsLong() + leadTicks, audience), program);
            for (var player : run.context.audience()) {
                if (!supported(player) || !program.dimension().equals(dimension.apply(player))) continue;
                if (runs.values().stream().filter(other -> other.deliveries.containsKey(player)).count() >= MAX_VIEWER_RUNS)
                    throw new IllegalStateException("Cinematic viewer budget");
                run.deliveries.put(player, new Delivery(viewers.get(player)));
            }
            runs.put(run.id(), run);
            owned.add(run);
            return run;
        }

        @Override
        public void close() {
            thread();
            if (!owners.remove(key, this)) return;
            for (var run : List.copyOf(owned)) run.close();
        }
    }

    private final class Execution implements Run {
        private final Registration owner;
        private final Context context;
        private final Program program;
        private final Map<UUID, Delivery> deliveries = new LinkedHashMap<>();
        private int eventCursor;

        private Execution(Registration owner, Context context, Program program) {
            this.owner = owner;
            this.context = context;
            this.program = program;
        }

        @Override public UUID id() { return context.run(); }
        @Override public long startTick() { return context.startTick(); }
        @Override public boolean active() { thread(); return runs.get(id()) == this; }

        @Override
        public void close() {
            thread();
            if (!runs.remove(id(), this)) return;
            owner.owned.remove(this);
            var remaining = List.copyOf(deliveries.entrySet());
            deliveries.clear();
            for (var entry : remaining) retire(this, entry.getKey(), entry.getValue(), true);
        }
    }

    private static final class Viewer {
        final long epoch;
        boolean optionalEnabled;
        boolean reducedMotion;

        private Viewer(long epoch, boolean optionalEnabled, boolean reducedMotion) {
            this.epoch = epoch;
            this.optionalEnabled = optionalEnabled;
            this.reducedMotion = reducedMotion;
        }
    }

    private static final class Delivery {
        final Viewer viewer;
        final Map<Integer, Lease> leases = new HashMap<>();
        boolean started;
        boolean reducedMotion;

        private Delivery(Viewer viewer) { this.viewer = viewer; }
    }
}
