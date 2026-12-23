package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiHudPlacement;
import dev.expertbridge.api.UiNodes;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiHudLayoutTest {
    private static final ActionId A = new ActionId("alpha:panel"), B = new ActionId("beta:panel");

    @Test
    void customPositionAndWindowScaleRoundTripWithoutCoveringVanillaControls() {
        var position = new UiHudPlacement.Position(50, 100);
        var placement = new UiHudPlacement(UiHudPlacement.Anchor.TOP_LEFT, 20, 116, 22, 8, position);
        var panel = UiNodes.node("panel", UiDocument.Kind.PANEL).size(116, 22).build();
        var hud = new UiDocument(A, UiHudPlacement.POSITION_SCHEMA, panel, UiDocument.Surface.HUD, placement);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, hud);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertEquals(UiHudPlacement.POSITION_SCHEMA, hud.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 45));
        var rect = UiHudLayout.place(400, 240, Map.of(A, placement), List.of()).get(A);
        assertEquals(new UiHudLayout.Rect(142, 172, 116, 22), rect);

        var style = dev.expertbridge.api.UiPresentation.DEFAULTS.withScale(115);
        var scaled = UiNodes.node("scaled", UiDocument.Kind.PANEL).size(120, 80).presentation(style).build();
        var window = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, new UiDocument(A, UiDocument.SCHEMA, scaled));
        assertEquals(window, UiWire.decode(UiWire.encode(window)));
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(window, 45));
    }

    @Test
    void positionsFollowPriorityAndResolveCollisionsAcrossAnchors() {
        var upper = new UiHudPlacement(UiHudPlacement.Anchor.TOP_RIGHT, 80, 120, 25, 8);
        var other = new UiHudPlacement(UiHudPlacement.Anchor.TOP_CENTER, 20, 120, 20, 8);
        var result = UiHudLayout.place(240, 100, Map.of(A, upper, B, other), List.of());
        assertEquals(new UiHudLayout.Rect(112, 8, 120, 25), result.get(A));
        assertEquals(new UiHudLayout.Rect(60, 37, 120, 20), result.get(B));
        assertEquals(Map.of(A, result.get(A)), UiHudLayout.place(240, 58, Map.of(A, upper, B, other), List.of()));
        var bottom = new UiHudPlacement(UiHudPlacement.Anchor.BOTTOM_RIGHT, 10, 120, 18, 8);
        var reserved = List.of(new UiHudLayout.Rect(220, 130, 120, 28));
        assertEquals(new UiHudLayout.Rect(212, 108, 120, 18),
                UiHudLayout.place(340, 160, Map.of(A, bottom), reserved).get(A));
    }

    @Test
    void placedHudRoundTripsAndExistingHudDowngrades() {
        var root = UiNodes.node("panel", UiDocument.Kind.PANEL).size(112, 24).build();
        var placement = new UiHudPlacement(UiHudPlacement.Anchor.TOP_LEFT, -4, 112, 24, 6);
        var document = new UiDocument(A, UiDocument.SCHEMA, root, UiDocument.Surface.HUD, placement);
        assertEquals(41, document.minimumSchema());
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, document);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 40));
        var previous = new UiWire.Snapshot(UUID.randomUUID(), 1, 1,
                new UiDocument(B, UiDocument.SCHEMA, root, UiDocument.Surface.HUD));
        var old = UiWire.decode(UiWire.encode(previous, 40));
        assertNull(old.document().hudPlacement());
        assertEquals(previous.document().root(), old.document().root());
    }
}
