package dev.expertbridge.api;

import static dev.expertbridge.api.UiDocument.Kind.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Server-owned tabs and a scrollable disclosure tree composed from standard UI controls. */
public final class UiNavigation {
    private static final int CONTROL_HEIGHT = 18;
    private static final int GAP = 4;
    private static final int SCROLLBAR_GAP = 5;
    private static final int MAX_TREE_ENTRIES = 256;
    private static final int MAX_TREE_DEPTH = 12;

    private UiNavigation() {}

    /**
     * Builds buttons with keys `key.tab.optionKey` and mounts the active pane beneath them.
     * The owner handles the switch action and publishes the new selection and pane together.
     */
    public static UiDocument.Node tabs(
            String key,
            int width,
            List<UiDocument.Option> options,
            String active,
            ActionId switchTab,
            UiDocument.Node pane) {
        checkWidth(width);
        Objects.requireNonNull(switchTab);
        Objects.requireNonNull(pane);
        var choice = new UiDocument.Choice(options, active);
        if (choice.options().size() > 16 || active.isEmpty()
                || pane.bounds().x() < 0 || pane.bounds().x() + pane.bounds().width() > width
                || pane.bounds().y() < 0) {
            throw new IllegalArgumentException("Invalid tabs layout or selection");
        }
        int columns = Math.min(4, (width + GAP) / 68);
        var panel = UiNodes.node(key, COLUMN);
        int rows = 0;
        for (int start = 0; start < choice.options().size(); start += columns) {
            int count = Math.min(columns, choice.options().size() - start);
            int buttonWidth = (width - (count - 1) * GAP) / count;
            var row = UiNodes.node(key + ".bar." + rows++, ROW).size(width, CONTROL_HEIGHT);
            for (var option : choice.options().subList(start, start + count)) {
                row.add(UiNodes.node(key + ".tab." + option.value(), BUTTON)
                        .size(buttonWidth, CONTROL_HEIGHT)
                        .text(option.label())
                        .tooltip(option.label())
                        .enabled(option.enabled())
                        .buttonState(option.value().equals(active))
                        .action(switchTab)
                        .build());
            }
            panel.add(row.build());
        }
        return panel.size(width, rows * (CONTROL_HEIGHT + GAP) + pane.bounds().y() + pane.bounds().height())
                .add(pane)
                .build();
    }

    public record Entry(String key, String label, boolean enabled, List<Entry> children) {
        public Entry {
            UiDocument.requireOpaqueKey(key);
            if (label == null || label.isBlank() || label.length() > 256) {
                throw new IllegalArgumentException("Invalid tree label");
            }
            children = List.copyOf(children);
        }
    }

    /**
     * Builds disclosure actions at `key.expand.entryKey` and selection checkboxes at
     * `key.select.entryKey`. Disclosure uses a button, while selection sends an explicit
     * boolean. The caller supplies the confirmed sets after authorizing the action.
     * A collapsed branch retains its selections.
     */
    public static UiDocument.Node tree(
            String key,
            int width,
            int viewportHeight,
            List<Entry> roots,
            Set<String> expanded,
            Set<String> selected,
            ActionId changeExpansion,
            ActionId changeSelection) {
        checkWidth(width);
        if (viewportHeight < CONTROL_HEIGHT || viewportHeight > 4096) {
            throw new IllegalArgumentException("Invalid tree viewport");
        }
        roots = List.copyOf(roots);
        expanded = Set.copyOf(expanded);
        selected = Set.copyOf(selected);
        Objects.requireNonNull(changeExpansion);
        Objects.requireNonNull(changeSelection);
        var entries = new HashMap<String, Entry>();
        index(roots, entries, 0);
        if (!entries.keySet().containsAll(selected)
                || expanded.stream().anyMatch(id -> !entries.containsKey(id) || entries.get(id).children().isEmpty())) {
            throw new IllegalArgumentException("Tree state references an unknown entry or leaf expansion");
        }
        var scroll = UiNodes.node(key, SCROLL).size(width, viewportHeight);
        place(roots, scroll, key, width, expanded, selected, changeExpansion, changeSelection, 0, true);
        return scroll.build();
    }

    private static void index(List<Entry> siblings, Map<String, Entry> entries, int depth) {
        for (var entry : siblings) {
            if (depth >= MAX_TREE_DEPTH || entries.size() >= MAX_TREE_ENTRIES
                    || entries.putIfAbsent(entry.key(), entry) != null) {
                throw new IllegalArgumentException("Tree exceeds its bounds or contains duplicate entry keys");
            }
            index(entry.children(), entries, depth + 1);
        }
    }

    private static void place(
            List<Entry> siblings, UiNodes.Builder scroll, String key, int width, Set<String> expanded,
            Set<String> selected, ActionId changeExpansion, ActionId changeSelection, int depth, boolean enabled) {
        for (var entry : siblings) {
            boolean active = enabled && entry.enabled();
            boolean open = expanded.contains(entry.key());
            int indent = Math.min(depth * 12, width / 3);
            var row = UiNodes.node(key + ".row." + entry.key(), PANEL).size(width, CONTROL_HEIGHT).enabled(active);
            if (!entry.children().isEmpty()) {
                row.add(UiNodes.node(key + ".expand." + entry.key(), BUTTON)
                        .at(indent, 0).size(CONTROL_HEIGHT, CONTROL_HEIGHT)
                        .text(open ? "▾" : "▸")
                        .tooltip(entry.label())
                        .action(changeExpansion)
                        .build());
            }
            int left = indent + CONTROL_HEIGHT + GAP;
            row.add(UiNodes.node(key + ".select." + entry.key(), CHECKBOX)
                    .at(left, 0).size(width - left - SCROLLBAR_GAP, CONTROL_HEIGHT)
                    .text(entry.label())
                    .tooltip(entry.label())
                    .checked(selected.contains(entry.key()))
                    .action(changeSelection)
                    .build());
            scroll.add(row.build());
            if (open) {
                place(entry.children(), scroll, key, width, expanded, selected, changeExpansion, changeSelection,
                        depth + 1, active);
            }
        }
    }

    private static void checkWidth(int width) {
        if (width < 96 || width > 620) throw new IllegalArgumentException("Invalid navigation width");
    }
}
