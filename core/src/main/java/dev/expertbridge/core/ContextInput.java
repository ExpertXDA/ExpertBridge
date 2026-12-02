package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.function.BiConsumer;

/** Exactly-one-mode, press ownership, bounded scroll, release-only chat whitelist. */
public final class ContextInput {
    private final BiConsumer<ActionId, EventType> sink;
    private List<InputContext> contexts = List.of();
    private Map<ActionId, List<Integer>> bindings = Map.of();
    private final Set<Integer> down = new HashSet<>(),
            owned = new HashSet<>(),
            blocked = new HashSet<>();
    private final Map<ActionId, Integer> held = new HashMap<>();
    private boolean chat, suppressed;
    private long scrollStart;
    private int scrollCount;
    private double scrollRemainder;

    public ContextInput(BiConsumer<ActionId, EventType> sink) {
        this.sink = sink;
    }

    public void configure(
            Collection<InputContext> contexts, Map<ActionId, List<Integer>> bindings) {
        reset();
        this.contexts = List.copyOf(contexts);
        this.bindings = Map.copyOf(bindings);
    }

    public Set<ActionId> managed() {
        var out = new HashSet<ActionId>();
        contexts.forEach(c -> out.addAll(c.actions()));
        return out;
    }

    public Set<ActionId> held() {
        return Set.copyOf(held.keySet());
    }

    private boolean matches(ActionId id, int key) {
        var keys = bindings.getOrDefault(id, List.of());
        return keys.contains(key) && down.containsAll(keys);
    }

    private void start(ActionId id, int key) {
        if (held.putIfAbsent(id, key) == null) {
            sink.accept(id, EventType.PRESS);
            sink.accept(id, EventType.HOLD_START);
        }
    }

    private void end(ActionId id) {
        if (held.remove(id) != null) {
            sink.accept(id, EventType.HOLD_END);
            sink.accept(id, EventType.RELEASE);
        }
    }

    private ActionId mode(InputContext c) {
        var active = c.modes().stream().filter(held::containsKey).toList();
        return active.size() == 1 ? active.getFirst() : null;
    }

    public boolean key(int key, int action, boolean inChat) {
        boolean wasOwned = owned.contains(key);
        if (action == 0) {
            down.remove(key);
            blocked.remove(key);
            owned.remove(key);
            for (var id : List.copyOf(held.keySet()))
                if (bindings.getOrDefault(id, List.of()).contains(key)) end(id);
            return wasOwned;
        }
        if (suppressed) {
            // Remember physical presses while a modal screen/focus loss owns input.
            if (action == 1) blocked.add(key);
            return false;
        }
        if (action == 2) return wasOwned;
        if (action != 1 || blocked.contains(key) || !down.add(key)) return wasOwned;
        if (inChat) return false;
        boolean handled = false;
        for (var c : contexts) {
            for (var id : c.modes())
                if (matches(id, key)) {
                    start(id, key);
                    handled = true;
                }
            if (matches(c.chatHold(), key)) {
                start(c.chatHold(), key);
                handled = true;
            }
            if (held.containsKey(c.chatHold()) || mode(c) == null) continue;
            for (var id : c.commands())
                if (matches(id, key)) {
                    var actual =
                            (down.contains(340) || down.contains(344))
                                    ? c.shiftCommands().getOrDefault(id, id)
                                    : id;
                    sink.accept(actual, EventType.PRESS);
                    handled = true;
                }
        }
        if (handled) owned.add(key);
        return handled;
    }

    public boolean scroll(double delta, long now) {
        if (suppressed) return false;
        if (!Double.isFinite(delta)) return false;
        for (var c : contexts)
            if (c.scrollMode().equals(mode(c)) && !held.containsKey(c.chatHold()) && !chat) {
                if (now - scrollStart >= 1000) {
                    scrollStart = now;
                    scrollCount = 0;
                }
                scrollRemainder = Math.max(-12, Math.min(12, scrollRemainder + delta));
                int steps = (int) scrollRemainder;
                scrollRemainder -= steps;
                int count = Math.min(Math.abs(steps), Math.max(0, 12 - scrollCount));
                for (int i = 0; i < count; i++)
                    sink.accept(steps > 0 ? c.scrollUp() : c.scrollDown(), EventType.PRESS);
                scrollCount += count;
                return true;
            }
        return false;
    }

    public void screen(boolean inChat, boolean otherScreen, boolean focused) {
        suppressed = !focused || otherScreen;
        if (suppressed) {
            reset();
            return;
        }
        if (inChat && !chat) {
            var keep = new HashSet<ActionId>();
            contexts.forEach(c -> keep.add(c.chatHold()));
            for (var id : List.copyOf(held.keySet())) if (!keep.contains(id)) end(id);
            blocked.addAll(down);
            down.removeIf(k -> held.values().stream().noneMatch(v -> v == k));
        }
        if (!inChat && chat) {
            blocked.addAll(down);
        }
        chat = inChat;
    }

    public void reset() {
        blocked.addAll(down);
        for (var id : List.copyOf(held.keySet())) end(id);
        down.clear();
        owned.clear();
        scrollRemainder = 0;
        chat = false;
    }
}
