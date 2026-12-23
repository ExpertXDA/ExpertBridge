package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiNodes;
import dev.expertbridge.api.UiPresentation;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UiAppearanceTest {
    @Test
    void roundTripsAppearanceWithNoDecorativeEffectsAndRequiresItsOwnerAndSchema() {
        var appearance = new UiPresentation.Appearance("example:regular", "example:medium", "example:bold",
                "", 9, 5, 7, 0xFF39465C);
        var style = new UiPresentation(UiPresentation.DEFAULT, true, false, 0, 0).withAppearance(appearance);
        var root = UiNodes.node("root", UiDocument.Kind.PANEL).size(120, 80).presentation(style).build();
        var action = new ActionId("example:window");
        var document = new UiDocument(action, UiPresentation.APPEARANCE_SCHEMA, root);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, document);

        byte[] encoded = UiWire.encode(snapshot);
        assertEquals(encoded.length, UiWire.encodedSize(snapshot));
        assertEquals(snapshot, UiWire.decode(encoded));
        assertEquals(UiPresentation.APPEARANCE_SCHEMA, document.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(action, 42, root));
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(new ActionId("other:window"), 43, root));
    }

    @Test
    void allowsPassiveAppearanceOnHudWithoutEnablingWindowEffects() {
        var appearance = new UiPresentation.Appearance("", "", "", "", 8, 4, 6, 0xFF39465C);
        var style = new UiPresentation(UiPresentation.DEFAULT, false, false, 0, 0).withAppearance(appearance);
        var root = UiNodes.node("root", UiDocument.Kind.PANEL).size(120, 80).presentation(style).build();
        var template = new ActionId("example:hud");
        UiSupport.validate(new UiDocument(template, 43, root, UiDocument.Surface.HUD));
        var audible = new UiPresentation(UiPresentation.DEFAULT, false, true, 1, 0).withAppearance(appearance);
        assertThrows(IllegalArgumentException.class, () -> UiSupport.validate(new UiDocument(template, 43,
                UiNodes.node("root", UiDocument.Kind.PANEL).size(120, 80).presentation(audible).build(), UiDocument.Surface.HUD)));
    }
}
