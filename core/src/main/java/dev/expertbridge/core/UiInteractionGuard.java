package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;

/** Live value refresh is opt-in; only identical interactive meanings can share an action barrier. */
final class UiInteractionGuard {
    private UiInteractionGuard() {}

    private record Entry(String path, Object node, boolean enabled) {}
    private record LiveLabelButton(UiDocument.Bounds bounds, ActionId action, boolean enabled, UiDocument.Control control) {}

    static boolean same(UiDocument before, UiDocument after) {
        return same(before, after, Set.of());
    }

    static boolean same(UiDocument before, UiDocument after, Set<String> liveLabelKeys) {
        if (!before.template().equals(after.template()) || before.surface() != after.surface()
                || !before.shortcuts().equals(after.shortcuts()))
            return false;
        return interactions(before.root(), liveLabelKeys).equals(interactions(after.root(), liveLabelKeys));
    }

    private static Map<String, Entry> interactions(UiDocument.Node root, Set<String> liveLabelKeys) {
        var result = new LinkedHashMap<String, Entry>();
        collect(root, "", true, liveLabelKeys, result);
        return result;
    }

    private static void collect(
            UiDocument.Node node, String parent, boolean allowed, Set<String> liveLabelKeys, Map<String, Entry> result) {
        boolean enabled = allowed && node.enabled();
        String path = parent + "/" + node.key();
        if (node.action() != null) {
            Object meaning=node;
            // Telemetry and frame envelopes do not change the input-mask contract. The server
            // consumer still validates current phase/consent; named child actions retain barriers.
            if(node.control() instanceof UiSceneOverlay o)meaning=List.of(node.key(),node.kind(),node.action(),o.actor(),o.reference().target(),o.reference().generation(),o.allowedMask());
            if (node.control() instanceof ChatSurface toolbar) {
                // Media leases refresh independently of the toolbar's lifecycle and buttons.
                meaning = List.of(node.kind(), node.action(), node.bounds(), node.text(), node.tooltip(),
                        toolbar.anchor(), toolbar.windowButton());
            }
            if (node.kind() == UiDocument.Kind.BUTTON
                    && (node.control() instanceof UiDocument.Plain || node.control() instanceof UiDocument.ButtonState)
                    && node.children().isEmpty() && liveLabelKeys.contains(node.key())) {
                meaning = new LiveLabelButton(node.bounds(), node.action(), node.enabled(), node.control());
            }
            result.put(node.key(), new Entry(path, meaning, enabled));
        }
        for (var child : node.children()) collect(child, path, enabled, liveLabelKeys, result);
    }
}
