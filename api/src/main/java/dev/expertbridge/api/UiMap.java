package dev.expertbridge.api;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * A two-dimensional map of data the owner has authorized for one viewer. Coordinates
 * increase right and down. A snapshot contains display data only, including all layers
 * that the viewer may toggle locally.
 */
public final class UiMap {
    public static final int SCHEMA = 40;
    public static final int MAX_LAYERS = 8;
    public static final int MAX_TILES = 24;
    public static final int MAX_CELLS = 8192;
    public static final int MAX_AREAS = 24;
    public static final int MAX_VERTICES = 512;
    public static final int MAX_MARKERS = 64;
    private static final double MAX_COORDINATE = 30_000_000;

    private UiMap() {}

    public record Point(double x, double y) {
        public Point {
            requireCoordinate(x);
            requireCoordinate(y);
        }
    }

    public record Extent(double left, double top, double right, double bottom) {
        public Extent {
            requireCoordinate(left);
            requireCoordinate(top);
            requireCoordinate(right);
            requireCoordinate(bottom);
            if (right - left < 0.001 || bottom - top < 0.001)
                throw new IllegalArgumentException("Map extent must have positive width and height");
        }

        public double width() { return right - left; }
        public double height() { return bottom - top; }

        private boolean contains(double x, double y) {
            return x >= left && x <= right && y >= top && y <= bottom;
        }
    }

    /** A row-major ARGB raster. Transparent cells allow lower layers to show through. */
    public record Tile(String key, Extent extent, int columns, int rows, List<Integer> colors) {
        public Tile {
            UiDocument.requireOpaqueKey(key);
            Objects.requireNonNull(extent);
            if (columns < 1 || columns > 128 || rows < 1 || rows > 128
                    || columns * rows > MAX_CELLS || colors.size() != columns * rows)
                throw new IllegalArgumentException("Map tile dimensions");
            colors = List.copyOf(colors);
        }

        /** Converts owner-computed scalar or noise values to display colors before transport. */
        public static Tile field(String key, Extent extent, int columns, int rows,
                                 List<Double> values, List<Stop> palette) {
            var stops = List.copyOf(palette);
            if (values.size() > MAX_CELLS || stops.size() < 2 || stops.size() > 32)
                throw new IllegalArgumentException("Map field limits");
            for (int i = 1; i < stops.size(); i++) {
                if (stops.get(i - 1).value() >= stops.get(i).value())
                    throw new IllegalArgumentException("Map palette stops must increase");
            }
            var colors = new ArrayList<Integer>(values.size());
            for (double value : values) {
                if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite map field value");
                Stop low = stops.getFirst();
                int color = low.color();
                for (int i = 1; i < stops.size() && value > low.value(); i++) {
                    Stop high = stops.get(i);
                    if (value <= high.value()) {
                        double span = high.value() - low.value();
                        double mix = Double.isFinite(span) ? (value - low.value()) / span
                                : (value / 2 - low.value() / 2) / (high.value() / 2 - low.value() / 2);
                        color = interpolate(low.color(), high.color(), mix);
                        break;
                    }
                    low = high;
                    color = high.color();
                }
                colors.add(color);
            }
            return new Tile(key, extent, columns, rows, colors);
        }
    }

    public record Stop(double value, int color) {
        public Stop {
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite map palette stop");
        }
    }

    public enum Pattern { SOLID, HATCH }

    /**
     * Polygon with an optional uncertainty hatch and tooltip. A positive lifetime starts
     * when the client first receives this area and continues through identical snapshots.
     * The owner can change or remove the area independently of its client-side expiry.
     */
    public record Area(String key, List<Point> vertices, int fill, int outline,
                       Pattern pattern, int lifetimeMillis, String tooltip) {
        public Area {
            UiDocument.requireOpaqueKey(key);
            Objects.requireNonNull(pattern);
            requireText(tooltip, 256);
            if (vertices.size() < 3 || vertices.size() > 64 || lifetimeMillis < 0 || lifetimeMillis > 3_600_000)
                throw new IllegalArgumentException("Map polygon limits");
            vertices = List.copyOf(vertices);
        }
    }

    /** A marker can submit its key to the map node's action when explicitly selectable. */
    public record Marker(String key, Point point, int color, String label, String tooltip, boolean selectable) {
        public Marker {
            UiDocument.requireOpaqueKey(key);
            Objects.requireNonNull(point);
            requireText(label, 64);
            requireText(tooltip, 256);
        }
    }

    public record Layer(String key, String label, boolean visibleInitially, List<Tile> tiles,
                        List<Area> areas, List<Marker> markers) {
        public Layer {
            UiDocument.requireOpaqueKey(key);
            requireText(label, 48);
            if (label.isBlank() || tiles.size() > MAX_TILES || areas.size() > MAX_AREAS
                    || markers.size() > MAX_MARKERS)
                throw new IllegalArgumentException("Map layer limits or missing label");
            tiles = List.copyOf(tiles);
            areas = List.copyOf(areas);
            markers = List.copyOf(markers);
            var tileKeys = new HashSet<String>();
            for (var tile : tiles) requireUnique(tileKeys, tile.key());
            var areaKeys = new HashSet<String>();
            for (var area : areas) requireUnique(areaKeys, area.key());
        }
    }

    /** Keep a stable ID across updates that should preserve this map's local viewport. */
    public record Scene(String id, Extent extent, List<Layer> layers) implements UiDocument.Control {
        public Scene {
            UiDocument.requireOpaqueKey(id);
            Objects.requireNonNull(extent);
            if (layers.isEmpty() || layers.size() > MAX_LAYERS)
                throw new IllegalArgumentException("Map layer count");
            layers = List.copyOf(layers);
            var layerKeys = new HashSet<String>();
            var markerKeys = new HashSet<String>();
            int tiles = 0, cells = 0, areas = 0, vertices = 0;
            for (var layer : layers) {
                requireUnique(layerKeys, layer.key());
                tiles += layer.tiles().size();
                areas += layer.areas().size();
                for (var tile : layer.tiles()) {
                    cells += tile.colors().size();
                    var box = tile.extent();
                    if (!extent.contains(box.left(), box.top()) || !extent.contains(box.right(), box.bottom()))
                        throw new IllegalArgumentException("Map tile outside extent");
                }
                for (var area : layer.areas()) {
                    vertices += area.vertices().size();
                    for (var point : area.vertices()) requireWithin(extent, point);
                }
                for (var marker : layer.markers()) {
                    requireUnique(markerKeys, marker.key());
                    requireWithin(extent, marker.point());
                }
            }
            if (tiles > MAX_TILES || cells > MAX_CELLS || areas > MAX_AREAS
                    || vertices > MAX_VERTICES || markerKeys.size() > MAX_MARKERS)
                throw new IllegalArgumentException("Map scene budget exceeded");
        }

        /** Replaces a tile by key, or adds it to an existing authorized layer. */
        public Scene withTile(String layerKey, Tile tile) {
            Objects.requireNonNull(tile);
            var changed = new ArrayList<>(layers);
            for (int i = 0; i < changed.size(); i++) {
                var layer = changed.get(i);
                if (!layer.key().equals(layerKey)) continue;
                var tiles = new ArrayList<>(layer.tiles());
                int position = tileIndex(layer, tile.key());
                if (position == tiles.size()) tiles.add(tile);
                else tiles.set(position, tile);
                changed.set(i, new Layer(layer.key(), layer.label(), layer.visibleInitially(),
                        tiles, layer.areas(), layer.markers()));
                return new Scene(id, extent, changed);
            }
            throw new IllegalArgumentException("Unknown map layer");
        }

        public boolean accepts(String markerKey) {
            return layers.stream().flatMap(layer -> layer.markers().stream())
                    .anyMatch(marker -> marker.selectable() && marker.key().equals(markerKey));
        }
    }

    private static int tileIndex(Layer layer, String key) {
        for (int i = 0; i < layer.tiles().size(); i++)
            if (layer.tiles().get(i).key().equals(key)) return i;
        return layer.tiles().size();
    }

    private static void requireCoordinate(double value) {
        if (!Double.isFinite(value) || Math.abs(value) > MAX_COORDINATE)
            throw new IllegalArgumentException("Map coordinate out of bounds");
    }

    private static void requireWithin(Extent extent, Point point) {
        if (!extent.contains(point.x(), point.y())) throw new IllegalArgumentException("Map point outside extent");
    }

    private static void requireText(String value, int max) {
        if (Objects.requireNonNull(value).length() > max)
            throw new IllegalArgumentException("Map text limit");
    }

    private static void requireUnique(HashSet<String> keys, String key) {
        if (!keys.add(key)) throw new IllegalArgumentException("Duplicate map key: " + key);
    }

    private static int interpolate(int from, int to, double mix) {
        int result = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int start = from >>> shift & 255, end = to >>> shift & 255;
            result |= (int) Math.round(start + (end - start) * mix) << shift;
        }
        return result;
    }
}
