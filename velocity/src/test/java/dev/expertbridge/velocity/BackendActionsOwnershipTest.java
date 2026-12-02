package dev.expertbridge.velocity;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.EventType;
import dev.expertbridge.api.Scope;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.Wire;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackendActionsOwnershipTest {
    @Test
    void rejectedProxyCollisionCannotBeGrantedOrRedefinedOnRetry() {
        var sent = new ArrayList<Wire.Packet>();
        var bridge = bridge(128, sent);
        var player = UUID.randomUUID();
        var peer = new BackendPeer("backend");
        var peers = new HashMap<UUID, BackendPeer>();
        peers.put(player, peer);
        var relay =
                new BackendActions(
                        LoggerFactory.getLogger(BackendActionsOwnershipTest.class),
                        bridge.backendInput(),
                        peers);
        var proxy = action("test:owned", "Proxy action");
        var hostile = action(proxy.id().value(), "Backend replacement");
        var changed = action(proxy.id().value(), "Changed replacement");
        var handle = bridge.input().action(proxy);

        receive(relay, player, peer, hostile);
        receive(relay, player, peer, hostile);
        receive(relay, player, peer, changed);

        assertTrue(peer.ids.isEmpty());
        bridge.connect(player);
        bridge.receive(player, Wire.encode(new Wire.Hello(1, "1.0.0")));
        assertTrue(lastManifest(sent).upserts().isEmpty());

        var proxyUpdate = action(proxy.id().value(), "Proxy update");
        handle.update(proxyUpdate).grant(player);
        assertEquals(List.of(proxyUpdate), lastManifest(sent).upserts());

        handle.close();
        receive(relay, player, peer, changed);
        assertEquals(Set.of(changed.id()), peer.ids);
        assertEquals(List.of(changed), lastManifest(sent).upserts());
    }

    @Test
    void failedManifestRollsBackDefinitionsAndAvailability() {
        var sent = new ArrayList<Wire.Packet>();
        var bridge = bridge(1, sent);
        var player = UUID.randomUUID();
        var peer = new BackendPeer("backend");
        var peers = new HashMap<UUID, BackendPeer>();
        peers.put(player, peer);
        var relay =
                new BackendActions(
                        LoggerFactory.getLogger(BackendActionsOwnershipTest.class),
                        bridge.backendInput(),
                        peers);
        var first = action("test:first", "First");
        var second = action("test:second", "Second");

        receive(relay, player, peer, first, second);

        assertTrue(peer.ids.isEmpty());
        var firstProxy = bridge.input().action(first);
        var secondProxy = bridge.input().action(second);
        bridge.connect(player);
        bridge.receive(player, Wire.encode(new Wire.Hello(1, "1.0.0")));
        assertTrue(lastManifest(sent).upserts().isEmpty());
        firstProxy.close();
        secondProxy.close();
    }

    private static BridgeServer bridge(int maxActions, List<Wire.Packet> sent) {
        return new BridgeServer(
                "network",
                "backend",
                "1.0.0",
                maxActions,
                40,
                5000,
                new BridgeServer.Transport() {
                    @Override
                    public void send(UUID player, byte[] data) {
                        sent.add(Wire.decode(data));
                    }

                    @Override
                    public void warn(UUID player, dev.expertbridge.api.ClientState state) {}
                },
                () -> 0,
                error -> {
                    throw error;
                });
    }

    private static ActionDefinition action(String id, String name) {
        return new ActionDefinition(
                new ActionId(id),
                "Test",
                name,
                "Description",
                Set.of(EventType.PRESS),
                List.of(65),
                Scope.BACKEND);
    }

    private static void receive(
            BackendActions relay,
            UUID player,
            BackendPeer peer,
            ActionDefinition... definitions) {
        relay.receive(
                player,
                peer,
                Wire.encode(new Wire.Manifest(0, 1, true, List.of(definitions), List.of())));
    }

    private static Wire.Manifest lastManifest(List<Wire.Packet> sent) {
        return sent.reversed().stream()
                .filter(Wire.Manifest.class::isInstance)
                .map(Wire.Manifest.class::cast)
                .findFirst()
                .orElseThrow();
    }
}
