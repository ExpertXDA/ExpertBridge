package dev.expertbridge.api;

import java.util.*;

/** Declarative input-only context, available since 1.1. No game-specific behavior. */
public record InputContext(
        ActionId id,
        Set<ActionId> modes,
        Set<ActionId> commands,
        ActionId scrollMode,
        ActionId scrollUp,
        ActionId scrollDown,
        ActionId chatHold,
        Map<ActionId, ActionId> shiftCommands) {
    public InputContext {
        Objects.requireNonNull(id);
        modes = Set.copyOf(modes);
        commands = Set.copyOf(commands);
        shiftCommands = Map.copyOf(shiftCommands);
        if (modes.isEmpty()
                || modes.size() > 8
                || commands.size() > 24
                || shiftCommands.size() > 8
                || !modes.contains(scrollMode)
                || !commands.containsAll(shiftCommands.keySet()))
            throw new IllegalArgumentException("Invalid input context");
        Objects.requireNonNull(scrollUp);
        Objects.requireNonNull(scrollDown);
        Objects.requireNonNull(chatHold);
    }

    public Set<ActionId> actions() {
        var a = new HashSet<>(modes);
        a.addAll(commands);
        a.add(scrollUp);
        a.add(scrollDown);
        a.add(chatHold);
        a.addAll(shiftCommands.values());
        return Set.copyOf(a);
    }
}
