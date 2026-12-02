package dev.expertbridge.core;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.InputContext;
import dev.expertbridge.api.Scope;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/** Server-thread registry for action definitions, player availability, and contexts. */
final class BridgeActionCatalog {
    enum Owner {
        PROXY,
        BACKEND
    }

    private record OwnedDefinition(ActionDefinition definition, Owner owner) {}

    private final Map<ActionId, OwnedDefinition> definitions = new TreeMap<>();
    private final Map<UUID, Set<ActionId>> availability = new HashMap<>();
    private final Map<ActionId, InputContext> contexts = new TreeMap<>();
    private final int maxActions;
    private int manifestBudget = 65_536;

    BridgeActionCatalog(int maxActions) {
        this.maxActions = maxActions;
    }

    ActionDefinition definition(ActionId action) {
        var registered = definitions.get(action);
        return registered == null ? null : registered.definition();
    }

    Set<ActionId> visibleActions(UUID player) {
        var actions = new TreeSet<>(availability.getOrDefault(player, Set.of()));
        actions.retainAll(definitions.keySet());
        if (actions.size() > maxActions) {
            throw new IllegalStateException("Action limit exceeded");
        }
        return actions;
    }

    void configureManifestBudget(int bytes) {
        if (bytes < 128 || bytes > 1_048_576) {
            throw new IllegalArgumentException("Manifest budget must be 128..1048576 bytes");
        }
        manifestBudget = bytes;
    }

    void register(Owner owner, ActionDefinition definition) {
        if (encodedSize(definition) > manifestBudget) {
            throw new IllegalArgumentException("Action exceeds manifest budget");
        }
        if (definitions.putIfAbsent(definition.id(), new OwnedDefinition(definition, owner))
                != null) {
            throw new IllegalArgumentException("Action already owned: " + definition.id());
        }
    }

    void update(Owner owner, ActionDefinition definition) {
        var action = definition.id();
        var registered = definitions.get(action);
        if (registered == null) {
            throw new IllegalArgumentException("Unknown action");
        }
        requireOwner(action, registered, owner);
        for (var available : availability.values()) {
            if (available.contains(action)
                    && available.stream()
                                    .mapToInt(
                                            id ->
                                                    encodedSize(
                                                            id.equals(action)
                                                                    ? definition
                                                                    : definitions
                                                                            .get(id)
                                                                            .definition()))
                                    .sum()
                            > manifestBudget) {
                throw new IllegalArgumentException("Updated action exceeds player manifest budget");
            }
        }
        definitions.put(action, new OwnedDefinition(definition, owner));
    }

    boolean unregister(Owner owner, ActionId action) {
        var registered = definitions.get(action);
        if (registered == null) return false;
        requireOwner(action, registered, owner);
        definitions.remove(action);
        availability.values().forEach(available -> available.remove(action));
        return true;
    }

    void setAvailability(Owner owner, UUID player, ActionId action, boolean available) {
        var registered = definitions.get(action);
        if (registered == null) {
            throw new IllegalArgumentException("Unregistered action: " + action);
        }
        requireOwner(action, registered, owner);
        var actions = availability.computeIfAbsent(player, key -> new HashSet<>());
        if (available) {
            if (!actions.contains(action)) {
                if (actions.size() >= maxActions) {
                    throw new IllegalStateException("Action limit exceeded");
                }
                if (actions.stream()
                                        .mapToInt(
                                                id -> encodedSize(definitions.get(id).definition()))
                                        .sum()
                                + encodedSize(registered.definition())
                        > manifestBudget) {
                    throw new IllegalArgumentException("Player manifest byte budget exceeded");
                }
            }
            actions.add(action);
        } else {
            actions.remove(action);
        }
    }

    void leaveBackend(UUID player) {
        var actions = availability.get(player);
        if (actions != null) {
            actions.removeIf(
                    id -> {
                        var registered = definitions.get(id);
                        return registered == null
                                || registered.definition().scope() == Scope.BACKEND;
                    });
        }
    }

    void disconnect(UUID player) {
        availability.remove(player);
    }

    void registerContext(InputContext context) {
        if (contexts.containsKey(context.id())
                || contexts.size() >= 16
                || !definitions.keySet().containsAll(context.actions())) {
            throw new IllegalArgumentException(
                    "Context actions must be registered and context unique");
        }
        contexts.put(context.id(), context);
    }

    void unregisterContext(ActionId context) {
        contexts.remove(context);
    }

    List<InputContext> visibleContexts(Set<ActionId> actions) {
        return contexts.values().stream()
                .filter(context -> actions.containsAll(context.actions()))
                .toList();
    }

    long holdTimeout(ActionId action) {
        return contexts.values().stream().anyMatch(context -> context.actions().contains(action))
                ? 750
                : 3000;
    }

    private static void requireOwner(
            ActionId action, OwnedDefinition registered, Owner expected) {
        if (registered.owner() != expected) {
            throw new IllegalArgumentException("Action owned by another source: " + action);
        }
    }

    private static int encodedSize(ActionDefinition definition) {
        return Wire.encode(new Wire.Manifest(0, 0, true, List.of(definition), List.of())).length;
    }
}
