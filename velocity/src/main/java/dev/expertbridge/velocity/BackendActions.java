package dev.expertbridge.velocity;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.BridgeInput;
import dev.expertbridge.api.InputContext;
import dev.expertbridge.api.Scope;
import dev.expertbridge.core.Wire;

import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class BackendActions {
    private record DefinitionChange(
            ActionDefinition previous, ActionDefinition current) {}

    private final Logger log;
    private final BridgeInput input;
    private final Map<UUID, BackendPeer> peers;
    private final Map<ActionId, InputContext> contexts = new HashMap<>();
    private final Map<UUID, Set<ActionId>> playerContexts = new HashMap<>();
    private final Map<ActionId, ActionDefinition> registry = new HashMap<>();

    BackendActions(Logger log, BridgeInput input, Map<UUID, BackendPeer> peers) {
        this.log = log;
        this.input = input;
        this.peers = peers;
    }

    void replacePeer(UUID player, BackendPeer next) {
        var previous = peers.get(player);
        if (previous != null) {
            for (var id : previous.ids) {
                var definition = registry.get(id);
                if (definition != null && definition.scope() == Scope.NETWORK) next.ids.add(id);
            }
        }
        peers.put(player, next);
        if (previous != null) {
            previous.incoming.clear();
            releaseUnused(previous.ids);
        }
    }

    void removePeer(UUID player) {
        var previous = peers.remove(player);
        if (previous != null) {
            previous.incoming.clear();
            releaseUnused(previous.ids);
        }
    }

    void receive(UUID player, BackendPeer peer, byte[] payload) {
        final Wire.Packet packet;
        try {
            packet = Wire.decode(payload);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (packet instanceof Wire.Contexts config) {
            acceptContexts(player, peer, config);
            return;
        }
        if (!(packet instanceof Wire.Manifest m)) return;
        Set<ActionId> next = new HashSet<>(peer.ids);
        if (m.snapshot()) next.clear();
        for (var id : m.removes()) next.remove(id);
        for (var a : m.upserts()) next.add(a.id());
        if (next.size() > 128) return;
        var unused = new HashSet<>(peer.ids);
        unused.removeAll(next);
        unused.removeIf(id -> usedByOtherPeer(peer, id));
        long reclaimed = unused.stream().filter(registry::containsKey).count();
        long additions =
                m.upserts().stream()
                        .map(ActionDefinition::id)
                        .filter(id -> !registry.containsKey(id))
                        .distinct()
                        .count();
        if (registry.size() - reclaimed + additions > 4096) {
            log.warn("Backend action registry limit reached");
            return;
        }
        for (var a : m.upserts()) {
            var prior = registry.get(a.id());
            if (prior != null && !prior.equals(a)) {
                boolean usedElsewhere =
                        peers.values().stream()
                                .anyMatch(
                                        p ->
                                                p != peer
                                                        && !p.backend.equals(peer.backend)
                                                        && p.ids.contains(a.id()));
                if (usedElsewhere) {
                    log.warn(
                            "Action ID conflict rejected: {} from backend {}",
                            a.id(),
                            peer.backend);
                    return;
                }
            }
        }
        var definitions = new ArrayList<DefinitionChange>();
        var revoked = new ArrayList<ActionId>();
        var granted = new ArrayList<ActionId>();
        try {
            for (var id : new HashSet<>(peer.ids)) {
                if (!next.contains(id)) {
                    revoked.add(id);
                    input.availability(player, id, false);
                }
            }
            for (var id : unused) {
                var previous = registry.get(id);
                if (previous != null) {
                    definitions.add(new DefinitionChange(previous, null));
                    input.unregister(id);
                    registry.remove(id, previous);
                }
            }
            for (var a : m.upserts()) {
                var prior = registry.get(a.id());
                if (prior == null) {
                    input.register(a);
                    registry.put(a.id(), a);
                    definitions.add(new DefinitionChange(null, a));
                } else if (!prior.equals(a)) {
                    definitions.add(new DefinitionChange(prior, a));
                    input.update(a);
                    registry.put(a.id(), a);
                }
            }
            for (var id : next) {
                if (!peer.ids.contains(id)) granted.add(id);
                input.availability(player, id, true);
            }
            peer.ids = next;
        } catch (IllegalArgumentException | IllegalStateException e) {
            rollback(player, granted, revoked, definitions);
            log.warn("Rejected backend action manifest: {}", e.getMessage());
        }
    }

    private void rollback(
            UUID player,
            List<ActionId> granted,
            List<ActionId> revoked,
            List<DefinitionChange> definitions) {
        RuntimeException failure = null;
        for (int i = granted.size() - 1; i >= 0; i--) {
            try {
                input.availability(player, granted.get(i), false);
            } catch (RuntimeException error) {
                failure = suppress(failure, error);
            }
        }
        for (int i = definitions.size() - 1; i >= 0; i--) {
            var change = definitions.get(i);
            try {
                if (change.previous() == null) {
                    input.unregister(change.current().id());
                    registry.remove(change.current().id(), change.current());
                } else if (change.current() == null) {
                    input.register(change.previous());
                    registry.put(change.previous().id(), change.previous());
                } else {
                    input.update(change.previous());
                    registry.put(change.previous().id(), change.previous());
                }
            } catch (RuntimeException error) {
                failure = suppress(failure, error);
            }
        }
        for (int i = revoked.size() - 1; i >= 0; i--) {
            try {
                input.availability(player, revoked.get(i), true);
            } catch (RuntimeException error) {
                failure = suppress(failure, error);
            }
        }
        if (failure != null) log.error("Failed to roll back backend action manifest", failure);
    }

    private boolean usedByOtherPeer(BackendPeer peer, ActionId id) {
        return peers.values().stream()
                .anyMatch(candidate -> candidate != peer && candidate.ids.contains(id));
    }

    private void releaseUnused(Set<ActionId> candidates) {
        RuntimeException failure = null;
        for (var id : Set.copyOf(candidates)) {
            if (!registry.containsKey(id)
                    || peers.values().stream().anyMatch(peer -> peer.ids.contains(id))) {
                continue;
            }
            try {
                input.unregister(id);
                registry.remove(id);
            } catch (RuntimeException error) {
                failure = suppress(failure, error);
            }
        }
        if (failure != null) throw failure;
    }

    private static RuntimeException suppress(RuntimeException failure, RuntimeException error) {
        if (failure == null) return error;
        if (failure != error && failure.getSuppressed().length < 16) failure.addSuppressed(error);
        return failure;
    }

    void clearContexts(UUID player) {
        playerContexts.remove(player);
        for (var id : List.copyOf(contexts.keySet()))
            if (playerContexts.values().stream().noneMatch(set -> set.contains(id))) {
                input.unregisterContext(id);
                contexts.remove(id);
            }
    }

    private void acceptContexts(UUID player, BackendPeer peer, Wire.Contexts config) {
        var next = new HashSet<ActionId>();
        try {
            for (var context : config.contexts()) {
                if (!peer.ids.containsAll(context.actions())) return;
                var previous = contexts.get(context.id());
                if (previous != null && !previous.equals(context)) return;
                if (previous == null) {
                    input.registerContext(context);
                    contexts.put(context.id(), context);
                }
                next.add(context.id());
            }
            playerContexts.put(player, next);
            for (var id : List.copyOf(contexts.keySet()))
                if (playerContexts.values().stream().noneMatch(set -> set.contains(id))) {
                    input.unregisterContext(id);
                    contexts.remove(id);
                }
        } catch (IllegalArgumentException error) {
            log.warn("Rejected backend context: {}", error.getMessage());
        }
    }
}
