package dev.expertbridge.api;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/** Cosmetic world blueprints. The caller supplies authoritative statuses for all cells. */
public interface Blueprints {
    int MAX_CELLS = 1024;
    int MAX_PORTS = 96;

    enum Status { MISSING, INCORRECT, CORRECT }

    enum Rotation {
        NORTH, EAST, SOUTH, WEST;

        public Offset rotate(Offset offset) {
            return switch (this) {
                case NORTH -> offset;
                case EAST -> new Offset(-offset.z(), offset.y(), offset.x());
                case SOUTH -> new Offset(-offset.x(), offset.y(), -offset.z());
                case WEST -> new Offset(offset.z(), offset.y(), -offset.x());
            };
        }
    }

    record Offset(int x, int y, int z) {
        public Offset {
            if (Math.abs((long) x) > 256 || Math.abs((long) y) > 256 || Math.abs((long) z) > 256)
                throw new IllegalArgumentException("Blueprint offset exceeds 256 blocks");
        }
    }

    enum Face {
        NORTH(180, 0), EAST(270, 0), SOUTH(0, 0), WEST(90, 0), UP(0, -90), DOWN(0, 90);

        private final int yaw;
        private final int pitch;

        Face(int yaw, int pitch) {
            this.yaw = yaw;
            this.pitch = pitch;
        }

        public int yaw(Rotation rotation) {
            return pitch == 0 ? (yaw + rotation.ordinal() * 90) % 360 : yaw;
        }

        public int pitch() { return pitch; }
    }

    enum PortKind { INPUT, OUTPUT, BIDIRECTIONAL }

    record Port(Offset cell, Face face, PortKind kind) {
        public Port {
            Objects.requireNonNull(cell);
            Objects.requireNonNull(face);
            Objects.requireNonNull(kind);
        }
    }

    record Definition(ActionId id, long revision, Set<Offset> cells, Set<Port> ports,
                      Map<Status, WorldVisuals.DisplayTemplate> palette,
                      Map<PortKind, WorldVisuals.DisplayTemplate> portPalette,
                      Map<String, Map<Status, WorldVisuals.DisplayTemplate>> appearances) {
        public Definition(ActionId id, long revision, Set<Offset> cells, Set<Port> ports,
                          Map<Status, WorldVisuals.DisplayTemplate> palette,
                          Map<PortKind, WorldVisuals.DisplayTemplate> portPalette) {
            this(id, revision, cells, ports, palette, portPalette, Map.of());
        }

        public Definition {
            Objects.requireNonNull(id);
            cells = Set.copyOf(cells);
            ports = Set.copyOf(ports);
            palette = cellPalette(palette);
            portPalette = Map.copyOf(portPalette);
            appearances = Map.copyOf(appearances);
            if (revision < 1 || cells.isEmpty() || cells.size() > MAX_CELLS || ports.size() > MAX_PORTS)
                throw new IllegalArgumentException("Invalid blueprint revision or size");
            if (appearances.size() > 16) throw new IllegalArgumentException("Too many blueprint appearances");
            var validated = new java.util.HashMap<String, Map<Status, WorldVisuals.DisplayTemplate>>();
            appearances.forEach((key, value) -> {
                if (!key.matches("[a-z0-9][a-z0-9_.-]{0,63}"))
                    throw new IllegalArgumentException("Invalid blueprint appearance: " + key);
                validated.put(key, cellPalette(value));
            });
            appearances = Map.copyOf(validated);
            for (var port : ports) {
                if (!cells.contains(port.cell()) || !portPalette.containsKey(port.kind()))
                    throw new IllegalArgumentException("Blueprint port has no cell or template");
            }
        }

        private static Map<Status, WorldVisuals.DisplayTemplate> cellPalette(Map<Status, WorldVisuals.DisplayTemplate> input) {
            var palette = Map.copyOf(input);
            if (palette.size() != Status.values().length
                    || palette.values().stream().anyMatch(template -> template.kind() != WorldVisuals.DisplayKind.BLOCK))
                throw new IllegalArgumentException("Blueprint needs one block template for each cell status");
            return palette;
        }
    }

    record Placement(String dimension, int x, int y, int z, Rotation rotation, OptionalInt layer) {
        public Placement {
            Visuals.resource(dimension);
            Objects.requireNonNull(rotation);
            Objects.requireNonNull(layer);
        }

        public boolean shows(Offset cell) {
            return layer.isEmpty() || layer.getAsInt() == cell.y();
        }
    }

    /** Opens the scope of an enabled server plugin. Calls are confined to the Bridge owner thread. */
    Owner owner(String pluginName);

    Collection<Definition> definitions();

    interface Owner extends Subscription {
        /** A new revision replaces the definition for future views. Open views retain their definition. */
        void register(Definition definition);
        boolean unregister(ActionId id);

        /** Empty when the viewer cannot receive the frame, or is in another dimension. */
        Optional<View> open(UUID viewer, ActionId id, Placement placement, Map<Offset, Status> status);
        /** Reveals occupied layers bottom to top on the backend tick clock. Zero opens immediately. */
        Optional<View> open(UUID viewer, ActionId id, Placement placement, Map<Offset, Status> status,
                            int ticksPerLayer);
    }

    interface View extends Subscription {
        long revision();
        boolean update(long expectedRevision, Map<Offset, Status> changes);
        boolean place(long expectedRevision, Placement placement);
        /** Selects a registered appearance or restores the default palette with Optional.empty(). */
        boolean setAppearance(long expectedRevision, Optional<String> appearance);
    }
}
