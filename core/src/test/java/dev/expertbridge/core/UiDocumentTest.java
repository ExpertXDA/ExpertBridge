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
