package dev.expertbridge.api;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Client-side conduit displays. The consumer remains responsible for energy and inventory state. */
public interface NetworkVisuals {
    int MAX_ROUTE_LEGS = 5;
    int MAX_ENERGY_GROUP_EDGES = 5;

    enum Flow { UNPOWERED, WAITING, FORWARD, REVERSE, OVERLOADED }

    record Style(Map<Flow, List<WorldVisuals.DisplayTemplate>> energy,
                 List<WorldVisuals.DisplayTemplate> cargo) {
        public Style {
            var palettes = new EnumMap<Flow, List<WorldVisuals.DisplayTemplate>>(Flow.class);
            energy.forEach((flow, entries) -> palettes.put(flow, List.copyOf(entries)));
            energy = Map.copyOf(palettes);
            cargo = List.copyOf(cargo);
            if (energy.size() != Flow.values().length || energy.values().stream().anyMatch(List::isEmpty)
                    || energy.values().stream().mapToInt(List::size).sum() > 64
                    || cargo.isEmpty() || cargo.size() > 64)
                throw new IllegalArgumentException("Network palette bounds");
            if (energy.values().stream().flatMap(List::stream)
                    .anyMatch(template -> template.kind() != WorldVisuals.DisplayKind.BLOCK)
                    || cargo.stream().anyMatch(template -> template.kind() != WorldVisuals.DisplayKind.ITEM))
                throw new IllegalArgumentException("Network energy needs block displays and cargo needs item displays");
        }
    }

    /** One independently updatable edge. Colors are entries in the selected flow's palette. */
    record Energy(Visuals.Vec from, Visuals.Vec to, Flow flow, int color, double intensity, double pulsesPerSecond) {
        public Energy {
            Objects.requireNonNull(from);
            Objects.requireNonNull(to);
            Objects.requireNonNull(flow);
            double length = distance(from, to);
            if (length < .001 || length > 1024 || color < 0
                    || !Double.isFinite(intensity) || intensity < 0 || intensity > 1
                    || !Double.isFinite(pulsesPerSecond) || pulsesPerSecond < 0 || pulsesPerSecond > 16)
                throw new IllegalArgumentException("Network edge bounds");
        }
    }

    /** Moves along the polyline. Dwell times are server ticks indexed by internal route point. */
    record Cargo(int model, List<Visuals.Vec> route, double distance, double blocksPerSecond,
                 Map<Integer, Integer> dwellTicks) {
        /** Moves without intermediate stops and waits at the final point. Zero speed holds its position. */
        public Cargo(int model, List<Visuals.Vec> route, double distance, double blocksPerSecond) {
            this(model, route, distance, blocksPerSecond, Map.of());
        }

        public Cargo {
            route = List.copyOf(route);
            dwellTicks = Map.copyOf(dwellTicks);
            if (model < 0 || route.size() < 2 || route.size() > MAX_ROUTE_LEGS + 1
                    || !Double.isFinite(distance) || distance < 0 || !Double.isFinite(blocksPerSecond)
                    || blocksPerSecond < 0 || blocksPerSecond > 64)
                throw new IllegalArgumentException("Cargo bounds");
            double length = 0;
            for (int i = 1; i < route.size(); i++) {
                double leg = NetworkVisuals.distance(route.get(i - 1), route.get(i));
                if (leg < .001 || leg > 1024) throw new IllegalArgumentException("Cargo route leg bounds");
                length += leg;
            }
            if (distance > length) throw new IllegalArgumentException("Cargo starts beyond its route");
            for (var dwell : dwellTicks.entrySet()) {
                if (dwell.getKey() < 1 || dwell.getKey() >= route.size() - 1
                        || dwell.getValue() < 1 || dwell.getValue() > 72_000)
                    throw new IllegalArgumentException("Cargo dwell needs an internal route point and 1 to 72000 ticks");
            }
        }
    }

    /** Cosmetic IDs belong to one view. A failed upsert can be retried using the same ID. */
    interface View extends AutoCloseable {
        boolean energy(UUID id, Energy edge);
        /** Upserts one independent group of adjacent or related edges. Keep the order stable for partial updates. */
        default boolean energyGroup(UUID id, List<Energy> edges) {
            throw new UnsupportedOperationException("Grouped energy visuals are unavailable");
        }
        boolean cargo(UUID id, Cargo item);
        /** Enqueues a batch in iteration order and returns acceptance for each item. */
        Map<UUID, Boolean> cargo(Map<UUID, Cargo> items);
        void remove(UUID id);
        @Override void close();
    }

    interface Network extends AutoCloseable {
        boolean prepare(UUID viewer);
        boolean ready(UUID viewer, String dimension);
        Optional<View> open(UUID viewer, String dimension);
        @Override void close();
    }

    Network create(String pluginName, Style style);

    /** Opens a named network definition. Active IDs must be closed before they can be registered again. */
    default Network create(String pluginName, ActionId id, long revision, Style style) {
        throw new UnsupportedOperationException("Named networks are unavailable");
    }

    private static double distance(Visuals.Vec first, Visuals.Vec second) {
        return Math.hypot(Math.hypot(first.x() - second.x(), first.y() - second.y()), first.z() - second.z());
    }
}
