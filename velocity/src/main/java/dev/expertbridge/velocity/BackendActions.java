package dev.expertbridge.velocity;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.BridgeInput;
import dev.expertbridge.api.InputContext;
import dev.expertbridge.api.Scope;
import dev.expertbridge.core.Wire;

import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class BackendActions {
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

    void retainNetworkActions(BackendPeer previous, BackendPeer next) {
        if (previous == null) return;
        for (var id : previous.ids) {
            var definition = registry.get(id);
            if (definition != null && definition.scope() == Scope.NETWORK) next.ids.add(id);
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
        for (var a : m.upserts()) {
            if (!registry.containsKey(a.id()) && registry.size() >= 4096) {
                log.warn("Backend action registry limit reached");
                return;
            }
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
        try {
            for (var a : m.upserts()) {
                var prior = registry.put(a.id(), a);
                if (prior == null) input.register(a);
                else if (!prior.equals(a)) input.update(a);
            }
            for (var id : new HashSet<>(peer.ids))
                if (!next.contains(id)) input.availability(player, id, false);
            for (var id : next) input.availability(player, id, true);
            peer.ids = next;
        } catch (IllegalArgumentException | IllegalStateException e) {
            log.warn("Rejected backend action manifest: {}", e.getMessage());
        }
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
