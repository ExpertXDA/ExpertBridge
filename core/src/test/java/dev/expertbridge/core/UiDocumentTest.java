package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiDocumentTest {
    private final UiDocument.Bounds bounds = new UiDocument.Bounds(0, 0, 100, 20);
    private UiDocument.Node text(String key) { return UiDocument.Node.leaf(key, UiDocument.Kind.TEXT, bounds, "Привет / Hello"); }
    private UiDocument document(List<UiDocument.Node> nodes) {
        return new UiDocument(new ActionId("test:window"),UiDocument.SCHEMA,
            new UiDocument.Node("root", UiDocument.Kind.COLUMN, bounds, "", null, true, nodes));
    }
    @Test void duplicateIdentityRejected() {
        assertThrows(IllegalArgumentException.class, () -> document(List.of(text("same"), text("same"))));
    }
    @Test void foreignActionRejected() {
        var button = new UiDocument.Node("button", UiDocument.Kind.BUTTON, bounds, "Run", new ActionId("other:run"), true, List.of());
        assertThrows(IllegalArgumentException.class, () -> document(List.of(button)));
    }

    @Test void shortcutTargetsMustExistAndChordsMustBeUnique() {
        var button = new UiDocument.Node("run", UiDocument.Kind.BUTTON, bounds, "Run", new ActionId("test:run"), true, List.of());
        var doc = document(List.of(button, text("label")));
        var lower = new UiShortcut("run", 'r', UiShortcut.Modifier.CONTROL);
        var upper = new UiShortcut("run", 'R', UiShortcut.Modifier.CONTROL);
        assertEquals(upper, lower);
        assertThrows(IllegalArgumentException.class, () -> doc.withShortcuts(List.of(lower, upper)));
        assertThrows(IllegalArgumentException.class, () -> doc.withShortcuts(List.of(new UiShortcut("missing", 'D', UiShortcut.Modifier.ALT))));
        assertThrows(IllegalArgumentException.class, () -> doc.withShortcuts(List.of(new UiShortcut("label", 'D', UiShortcut.Modifier.ALT))));
        assertThrows(IllegalArgumentException.class, () -> new UiShortcut("run", '\u00e9', UiShortcut.Modifier.CONTROL));
    }

    @Test void shortcutsRoundTripAndOlderSchemasKeepTheButton() {
        var button = new UiDocument.Node("run", UiDocument.Kind.BUTTON, bounds, "Run", new ActionId("test:run"), true, List.of());
        var doc = document(List.of(button)).withShortcuts(List.of(
                new UiShortcut("run", '2', UiShortcut.Modifier.CONTROL, true),
                new UiShortcut("run", 'M', UiShortcut.Modifier.ALT)));
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 2, doc);
        byte[] current = UiWire.encode(snapshot);
        assertEquals(current.length, UiWire.encodedSize(snapshot));
        assertEquals(snapshot, UiWire.decode(current));
        var old = UiWire.decode(UiWire.encode(snapshot, UiHudPlacement.SCHEMA));
        assertEquals(doc.root(), old.document().root());
        assertTrue(old.document().shortcuts().isEmpty());
        assertEquals(doc.minimumSchema(), old.document().minimumSchema());
    }

    @Test void replacingASubtreeKeepsOnlyShortcutsWithRemainingButtons() {
        var button = new UiDocument.Node("run", UiDocument.Kind.BUTTON, bounds, "Run", new ActionId("test:run"), true, List.of());
        var shortcut = new UiShortcut("run", 'R', UiShortcut.Modifier.CONTROL);
        var doc = document(List.of(button, text("label"))).withShortcuts(List.of(shortcut));
        var updated = UiTrees.replace(doc, "label", text("label"));
        assertEquals(List.of(shortcut), updated.shortcuts());
        assertTrue(UiTrees.replace(updated, "run", text("run")).shortcuts().isEmpty());
    }
    @Test void immutableDataAndFiniteGeometry() {
        var nodes = new ArrayList<UiDocument.Node>(); nodes.add(text("one"));
        var doc = document(nodes); nodes.clear(); assertEquals(2, doc.index().size());
        assertThrows(UnsupportedOperationException.class, () -> doc.index().clear());
        assertThrows(IllegalArgumentException.class, () -> new UiDocument.Bounds(0, 0, Double.NaN, 1));
    }
    @Test void excessiveDepthRejected() {
        UiDocument.Node node = text("end");
        for (int i = 0; i < 24; i++) node = new UiDocument.Node("p" + i, UiDocument.Kind.PANEL, bounds, "", null, true, List.of(node));
        var root = node;
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(new ActionId("test:window"),UiDocument.SCHEMA, root));
    }
    @Test void reorderAndClosedSessionCannotRestoreOldTree() {
        var id = UUID.randomUUID(); var original = document(List.of(text("old")));
        var updated = document(List.of(text("new"))); var replica = new UiReplica(id, 1, original);
        assertEquals(UiReplica.Result.RESYNC_REQUIRED, replica.replace(id, 2, 3, updated));
        assertSame(original, replica.document().orElseThrow());
        assertEquals(UiReplica.Result.APPLIED, replica.replace(id, 1, 2, updated));
        assertEquals(UiReplica.Result.STALE_REVISION, replica.replace(id, 1, 2, original));
        assertEquals(UiReplica.Result.STALE_SESSION, replica.replace(UUID.randomUUID(), 2, 3, original));
        replica.close(); assertEquals(UiReplica.Result.CLOSED, replica.replace(id, 2, 3, original));
        assertTrue(replica.document().isEmpty());
    }
}
