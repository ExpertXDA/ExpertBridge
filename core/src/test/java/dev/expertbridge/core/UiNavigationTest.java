package dev.expertbridge.core;

import static dev.expertbridge.api.UiDocument.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiNavigation;
import dev.expertbridge.api.UiNavigation.Entry;
import dev.expertbridge.api.UiNodes;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UiNavigationTest {
    private static final ActionId TEMPLATE = new ActionId("listing:workspace");
    private static final ActionId SWITCH = new ActionId("listing:switch");
    private static final ActionId EXPAND = new ActionId("listing:expand");
    private static final ActionId SELECT = new ActionId("listing:select");
    private static final List<Entry> ENTRIES = List.of(
            new Entry("group", "Group", true, List.of(
                    new Entry("one", "First", true, List.of()),
                    new Entry("two", "Second", true, List.of()))),
            new Entry("locked", "Locked", false, List.of(new Entry("hidden", "Child", true, List.of()))));

    private static UiDocument document(Set<String> expanded, Set<String> selected) {
        var tree = UiNavigation.tree("records", 200, 88, ENTRIES, expanded, selected, EXPAND, SELECT);
        var tabs = UiNavigation.tabs("panes", 200, List.of(
                new UiDocument.Option("summary", "Summary", true),
                new UiDocument.Option("records", "Records", true),
                new UiDocument.Option("locked", "Locked", false)), "records", SWITCH, tree);
        return new UiDocument(TEMPLATE, UiDocument.SCHEMA, tabs);
    }

    @Test
    void confirmedControlsUseExistingWireAndKeepMultipleSelectionsAcrossCollapsing() {
        var document = document(Set.of("group", "locked"), Set.of("one", "two"));
        UiSupport.validate(document);
        var packet = new UiWire.Snapshot(UUID.randomUUID(), 7, 1, document);
        assertEquals(packet, UiWire.decode(UiWire.encode(packet)));
        var nodes = document.index();
        assertEquals(new UiDocument.ButtonState(true), nodes.get("panes.tab.records").control());
        assertEquals(SWITCH, nodes.get("panes.tab.summary").action());
        assertFalse(nodes.get("panes.tab.locked").enabled());
        assertFalse(nodes.get("records.row.hidden").enabled());
        assertEquals(new UiDocument.Toggle(true), nodes.get("records.select.one").control());
        assertEquals(new UiDocument.Toggle(true), nodes.get("records.select.two").control());
        assertTrue(UiSupport.actionValue(nodes.get("records.select.one"), "false"));
        assertFalse(UiSupport.actionValue(nodes.get("records.select.one"), "one"));
        var collapsed = document(Set.of(), Set.of("one", "two"));
        assertFalse(collapsed.index().containsKey("records.select.one"));
        assertTrue(collapsed.index().containsKey("records.expand.group"));
        assertEquals(new UiDocument.Toggle(true),
                document(Set.of("group"), Set.of("one", "two")).index().get("records.select.two").control());
    }

    @Test
    void invalidHiddenAndSelectedEntriesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> document(Set.of("one"), Set.of()));
        assertThrows(IllegalArgumentException.class, () -> document(Set.of(), Set.of("unknown")));
        var duplicate = new Entry("one", "Duplicate", true, List.of());
        assertThrows(IllegalArgumentException.class, () -> UiNavigation.tree(
                "records", 200, 88, List.of(ENTRIES.getFirst(), duplicate),
                Set.of(), Set.of(), EXPAND, SELECT));
        assertThrows(IllegalArgumentException.class, () -> UiNavigation.tabs(
                "panes", 200, List.of(new UiDocument.Option("summary", "Summary", true)), "unknown", SWITCH,
                UiNodes.node("heading", TEXT).build()));
    }
}
