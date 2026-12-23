package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiMap;
import dev.expertbridge.api.UiNodes;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiMapTest {
    private static final UiMap.Extent EXTENT = new UiMap.Extent(0, 0, 100, 100);
    private static final ActionId TEMPLATE = new ActionId("maps:test");

    @Test
    void mapNegotiatesItsOwnWindowSchemaAndRoundTripsEveryLayer() {
        var document = document(scene(), true);
        assertEquals(UiMap.SCHEMA, document.minimumSchema());
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW, 39).contains(UiDocument.Kind.MAP));
        assertTrue(UiSupport.components(UiDocument.Surface.WINDOW, 40).contains(UiDocument.Kind.MAP));
        UiSupport.validate(document);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 42, 1, document);
        var encoded = UiWire.encode(snapshot);
        assertEquals(snapshot, UiWire.decode(encoded));
        for (int i = 0; i < encoded.length; i++) {
            byte[] truncated = Arrays.copyOf(encoded, i);
            assertThrows(IllegalArgumentException.class, () -> UiWire.decode(truncated));
        }
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 39));
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(TEMPLATE, 39, document.root()));
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(TEMPLATE, UiMap.SCHEMA,
                document.root(), UiDocument.Surface.HUD));
    }

    @Test
    void onlyDisclosedSelectableMarkersReachTheActionHandlerAndChangesRenewTheBarrier() {
        var scene = scene();
        var document = document(scene, true);
        var node = document.index().get("map");
        assertTrue(UiSupport.actionValue(node, "station"));
        assertFalse(UiSupport.actionValue(node, "observatory"));
        assertFalse(UiSupport.actionValue(node, "withheld"));
        assertFalse(UiSupport.actionValue(document(scene, false).index().get("map"), "station"));
        var change = new UiMap.Tile("heat", EXTENT, 1, 1, List.of(0xffffff00));
        var next = scene.withTile("terrain", change);
        assertEquals(List.of(change), next.layers().getFirst().tiles());
        assertEquals(scene.layers().getLast(), next.layers().getLast());
        assertFalse(UiInteractionGuard.same(document, document(next, true)));
        assertTrue(UiInteractionGuard.same(document(scene, false), document(next, false)));
    }

    @Test
    void fieldsResolveToColorsAndRejectInvalidOrDuplicateData() {
        var map = scene();
        assertEquals(List.of(0xff000000, 0xff808080, 0xffffffff), map.layers().getFirst().tiles().getFirst().colors());
        assertThrows(IllegalArgumentException.class, () -> new UiMap.Extent(1, 2, Double.NaN, 3));
        assertThrows(IllegalArgumentException.class, () -> map.withTile("withheld", map.layers().getFirst().tiles().getFirst()));
        assertThrows(IllegalArgumentException.class, () -> new UiMap.Scene("site", EXTENT,
                List.of(map.layers().getFirst(), map.layers().getFirst())));
        var outside = new UiMap.Tile("outside", new UiMap.Extent(0, 0, 200, 200), 1, 1, List.of(0));
        assertThrows(IllegalArgumentException.class, () -> map.withTile("terrain", outside));
    }

    @Test
    void viewportWindowAllocatesMapSpaceAtDifferentGuiScales() {
        var root = UiNodes.node("window", UiDocument.Kind.COLUMN).size(310, 190)
                .tooltip(UiDocument.VIEWPORT_WINDOW)
                .add(UiNodes.node("map", UiDocument.Kind.MAP).size(300, 180).map(scene()).build())
                .build();
        var document = new UiDocument(TEMPLATE, UiMap.SCHEMA, root);
        assertEquals(UiMap.SCHEMA, document.minimumSchema());
        var wide = UiResponsiveLayout.window(root, 550, 360, (text, width) -> 9).children().getFirst();
        var narrow = UiResponsiveLayout.window(root, 275, 180, (text, width) -> 9).children().getFirst();
        assertEquals(new UiDocument.Bounds(0, 0, 518, 312), wide.bounds());
        assertEquals(new UiDocument.Bounds(0, 0, 243, 132), narrow.bounds());
    }

    private static UiDocument document(UiMap.Scene scene, boolean actionable) {
        var map = UiNodes.node("map", UiDocument.Kind.MAP).size(180, 100).map(scene);
        if (actionable) map.action(new ActionId("maps:marker"));
        var window = UiNodes.node("window", UiDocument.Kind.PANEL).size(200, 120).add(map.build());
        return new UiDocument(TEMPLATE, UiMap.SCHEMA, window.build());
    }

    private static UiMap.Scene scene() {
        var heat = UiMap.Tile.field("heat", EXTENT, 3, 1, List.of(-1.0, 0.0, 1.0),
                List.of(new UiMap.Stop(-1, 0xff000000), new UiMap.Stop(1, 0xffffffff)));
        var station = new UiMap.Marker("station", new UiMap.Point(50, 50), 0xff002234, "Station", "Click", true);
        var reference = new UiMap.Marker("observatory", new UiMap.Point(12, 13), 0xff555555, "Observatory", "", false);
        var area = new UiMap.Area("survey", List.of(new UiMap.Point(0, 0),
                new UiMap.Point(10, 0), new UiMap.Point(10, 10)), 0x55ffffff, 0xffffffff,
                UiMap.Pattern.HATCH, 2000, "Survey window");
        return new UiMap.Scene("site", EXTENT, List.of(
                new UiMap.Layer("terrain", "Terrain", true, List.of(heat), List.of(area), List.of(station)),
                new UiMap.Layer("atlas", "Atlas", false, List.of(), List.of(), List.of(reference))));
    }
}
