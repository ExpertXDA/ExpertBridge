package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;

/** Live value refresh is opt-in; only identical interactive meanings can share an action barrier. */
final class UiInteractionGuard {
    private UiInteractionGuard() {}

    private record Entry(String path, Object node, boolean enabled) {}

    static boolean same(UiDocument before, UiDocument after) {
        if (!before.template().equals(after.template()) || before.surface() != after.surface())
            return false;
        return interactions(before.root()).equals(interactions(after.root()));
    }

    private static Map<String, Entry> interactions(UiDocument.Node root) {
        var result = new LinkedHashMap<String, Entry>();
        collect(root, "", true, result);
        return result;
    }

    private static void collect(
            UiDocument.Node node, String parent, boolean allowed, Map<String, Entry> result) {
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
            result.put(node.key(), new Entry(path, meaning, enabled));
        }
        for (var child : node.children()) collect(child, path, enabled, result);
    }
}
