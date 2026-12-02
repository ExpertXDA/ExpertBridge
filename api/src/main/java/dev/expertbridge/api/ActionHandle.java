package dev.expertbridge.api;

import java.util.*;
import java.util.function.Consumer;

/** Convenient owner-scoped lifetime. Close on plugin disable, on the platform server thread. */
public final class ActionHandle implements AutoCloseable {
    private final BridgeInput input;
    private ActionDefinition definition;
    private boolean closed;
    private final List<Subscription> subscriptions = new ArrayList<>();

    ActionHandle(BridgeInput input, ActionDefinition definition) {
        this.input = input;
        this.definition = definition;
        input.register(definition);
    }

    public ActionId id() {
        return definition.id();
    }

    private void open() {
        if (closed) throw new IllegalStateException("Action is closed: " + id());
    }

    public ActionHandle grant(UUID player) {
        open();
        input.availability(player, id(), true);
        return this;
    }

    public ActionHandle revoke(UUID player) {
        open();
        input.availability(player, id(), false);
        return this;
    }

    public ActionHandle update(ActionDefinition next) {
        open();
        if (!next.id().equals(id()))
            throw new IllegalArgumentException("Stable action ID cannot change");
        input.update(next);
        definition = next;
        return this;
    }

    public Subscription onInput(Consumer<InputEvent> listener) {
        open();
        var s =
                input.onInput(
                        e -> {
                            if (e.action().equals(id())) listener.accept(e);
                        });
        subscriptions.add(s);
        return () -> {
            s.close();
            subscriptions.remove(s);
        };
    }

    @Override
    public void close() {
        if (closed) return;
        for (var s : List.copyOf(subscriptions)) s.close();
        subscriptions.clear();
        input.unregister(id());
        closed = true;
    }
}
