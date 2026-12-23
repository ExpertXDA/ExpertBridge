package dev.expertbridge.core;

import dev.expertbridge.api.UiMap;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;

final class UiMapWire {
    private UiMapWire() {}

    static void write(DataOutputStream out, UiMap.Scene scene) throws IOException {
        UiWire.text(out, scene.id());
        extent(out, scene.extent());
        out.writeByte(scene.layers().size());
        for (var layer : scene.layers()) {
            UiWire.text(out, layer.key());
            UiWire.text(out, layer.label());
            out.writeBoolean(layer.visibleInitially());
            out.writeByte(layer.tiles().size());
            for (var tile : layer.tiles()) {
                UiWire.text(out, tile.key());
                extent(out, tile.extent());
                out.writeByte(tile.columns());
                out.writeByte(tile.rows());
                for (int color : tile.colors()) out.writeInt(color);
            }
            out.writeByte(layer.areas().size());
            for (var area : layer.areas()) {
                UiWire.text(out, area.key());
                out.writeByte(area.vertices().size());
                for (var point : area.vertices()) point(out, point);
                out.writeInt(area.fill());
                out.writeInt(area.outline());
                out.writeByte(area.pattern().ordinal());
                out.writeInt(area.lifetimeMillis());
                UiWire.text(out, area.tooltip());
            }
            out.writeByte(layer.markers().size());
            for (var marker : layer.markers()) {
                UiWire.text(out, marker.key());
                point(out, marker.point());
                out.writeInt(marker.color());
                UiWire.text(out, marker.label());
                UiWire.text(out, marker.tooltip());
                out.writeBoolean(marker.selectable());
            }
        }
    }

    static UiMap.Scene read(DataInputStream in) throws IOException {
        String id = UiWire.text(in, 96);
        var bounds = extent(in);
        int count = count(in, UiMap.MAX_LAYERS);
        var layers = new ArrayList<UiMap.Layer>(count);
        int tilesLeft = UiMap.MAX_TILES, cellsLeft = UiMap.MAX_CELLS;
        int areasLeft = UiMap.MAX_AREAS, pointsLeft = UiMap.MAX_VERTICES, markersLeft = UiMap.MAX_MARKERS;
        for (int i = 0; i < count; i++) {
            String key = UiWire.text(in, 96);
            String label = UiWire.text(in, 48);
            boolean visible = UiWire.bool(in);
            int tileCount = count(in, tilesLeft);
            tilesLeft -= tileCount;
            var tiles = new ArrayList<UiMap.Tile>(tileCount);
            for (int t = 0; t < tileCount; t++) {
                String tileKey = UiWire.text(in, 96);
                var region = extent(in);
                int columns = count(in, 128), rows = count(in, 128);
                int cells = columns * rows;
                if (cells == 0 || cells > cellsLeft) throw new IllegalArgumentException("Map tile budget");
                cellsLeft -= cells;
                var colors = new ArrayList<Integer>(cells);
                for (int c = 0; c < cells; c++) colors.add(in.readInt());
                tiles.add(new UiMap.Tile(tileKey, region, columns, rows, colors));
            }
            int areaCount = count(in, areasLeft);
            areasLeft -= areaCount;
            var areas = new ArrayList<UiMap.Area>(areaCount);
            for (int a = 0; a < areaCount; a++) {
                String areaKey = UiWire.text(in, 96);
                int points = count(in, Math.min(64, pointsLeft));
                pointsLeft -= points;
                var vertices = new ArrayList<UiMap.Point>(points);
                for (int p = 0; p < points; p++) vertices.add(point(in));
                int fill = in.readInt(), outline = in.readInt();
                var pattern = UiMap.Pattern.values()[count(in, UiMap.Pattern.values().length - 1)];
                areas.add(new UiMap.Area(areaKey, vertices, fill, outline, pattern,
                        in.readInt(), UiWire.text(in, 256)));
            }
            int markerCount = count(in, markersLeft);
            markersLeft -= markerCount;
            var markers = new ArrayList<UiMap.Marker>(markerCount);
            for (int m = 0; m < markerCount; m++) {
                markers.add(new UiMap.Marker(UiWire.text(in, 96), point(in), in.readInt(),
                        UiWire.text(in, 64), UiWire.text(in, 256), UiWire.bool(in)));
            }
            layers.add(new UiMap.Layer(key, label, visible, tiles, areas, markers));
        }
        return new UiMap.Scene(id, bounds, layers);
    }

    private static int count(DataInputStream in, int limit) throws IOException {
        int count = in.readUnsignedByte();
        if (count > limit) throw new IllegalArgumentException("Map record count");
        return count;
    }

    private static void point(DataOutputStream out, UiMap.Point point) throws IOException {
        out.writeDouble(point.x());
        out.writeDouble(point.y());
    }

    private static UiMap.Point point(DataInputStream in) throws IOException {
        return new UiMap.Point(in.readDouble(), in.readDouble());
    }

    private static void extent(DataOutputStream out, UiMap.Extent extent) throws IOException {
        out.writeDouble(extent.left());
        out.writeDouble(extent.top());
        out.writeDouble(extent.right());
        out.writeDouble(extent.bottom());
    }

    private static UiMap.Extent extent(DataInputStream in) throws IOException {
        return new UiMap.Extent(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
    }
}
