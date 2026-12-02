package dev.expertbridge.api;

import java.util.UUID;
import java.util.function.Consumer;

/** Registers server-defined actions and receives input on the owning server thread. */
public interface BridgeInput {
    default ActionHandle action(ActionDefinition action) {
        return new ActionHandle(this, action);
    }

    void register(ActionDefinition action);

    void update(ActionDefinition action);

    void unregister(ActionId id);

    void availability(UUID player, ActionId id, boolean available);

    Subscription onInput(Consumer<InputEvent> listener);

    default boolean hasContextInput() {
        return false;
    }

    default void registerContext(InputContext context) {
        throw new UnsupportedOperationException("Context input unavailable");
    }

    default void unregisterContext(ActionId id) {}

    default boolean supportsContexts(UUID player) {
        return false;
    }

    default boolean supportsWheelInput(UUID player) {
        return false;
    }
}
