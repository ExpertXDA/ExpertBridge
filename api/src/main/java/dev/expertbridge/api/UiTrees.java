package dev.expertbridge.api;

import java.util.*;

/** Structural helpers preserve unchanged node identities and revalidate the complete immutable document. */
public final class UiTrees {
    private UiTrees() {}

    public static UiDocument replace(UiDocument document, String key, UiDocument.Node replacement) {
        Objects.requireNonNull(document);
        Objects.requireNonNull(replacement);
        if (!key.equals(replacement.key()) || !document.index().containsKey(key))
            throw new IllegalArgumentException("Replacement must target an existing stable key");
        var next = new UiDocument(document.template(), document.schema(), replace(document.root(), key, replacement),
                document.surface(), document.hudPlacement());
        if (document.shortcuts().isEmpty() || next.root().kind() == UiDocument.Kind.RADIAL) return next;
        var nodes = next.index();
        var shortcuts = document.shortcuts().stream()
                .filter(shortcut -> UiDocument.shortcutButton(nodes.get(shortcut.button()))).toList();
        return shortcuts.isEmpty() ? next : next.withShortcuts(shortcuts);
    }

    private static UiDocument.Node replace(
            UiDocument.Node node, String key, UiDocument.Node replacement) {
        if (node.key().equals(key)) return replacement;
        boolean changed = false;
        var children = new ArrayList<UiDocument.Node>();
        for (var child : node.children()) {
            var next = replace(child, key, replacement);
            children.add(next);
            changed |= next != child;
        }
        return changed
                ? new UiDocument.Node(
                        node.key(),
                        node.kind(),
                        node.bounds(),
                        node.text(),
                        node.action(),
                        node.enabled(),
                        children,
                        node.control(),
                        node.tooltip())
                : node;
    }
}
