package dev.expertbridge.core;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Per-connection manifest revisions and the action IDs published in them. */
final class BridgeManifest {
    private final Set<ActionId> visible = new HashSet<>();
    private long revision;
    private long acknowledged = -1;

    Set<ActionId> visible() {
        return visible;
    }

    boolean matches(long candidate) {
        return candidate == revision;
    }

    boolean acknowledged() {
        return acknowledged == revision;
    }

    void acknowledge(long acceptedRevision) {
        acknowledged = acceptedRevision;
    }

    void reset() {
        visible.clear();
        revision = 0;
        acknowledged = -1;
    }

    void publish(
            UUID player,
            LongSupplier epoch,
            boolean snapshot,
            List<ActionDefinition> upserts,
            List<ActionId> removals,
            BridgeServer.Transport transport) {
        if (!snapshot && upserts.isEmpty() && removals.isEmpty()) {
            return;
        }

        // Spigot limits outgoing payload to 32766 bytes. Split manifests into bounded ordered
        // revisions.
        var batch = new ArrayList<ActionDefinition>();
        boolean first = true;
        for (var definition : upserts) {
            var candidate = new ArrayList<>(batch);
            candidate.add(definition);
            try {
                encode(epoch.getAsLong(), revision + 1, snapshot, candidate, removals, first);
                batch = candidate;
            } catch (IllegalArgumentException invalid) {
                if (batch.isEmpty()) {
                    throw invalid;
                }
                transport.send(
                        player,
                        encode(epoch.getAsLong(), ++revision, snapshot, batch, removals, first));
                first = false;
                batch = new ArrayList<>();
                batch.add(definition);
            }
        }
        transport.send(
                player, encode(epoch.getAsLong(), ++revision, snapshot, batch, removals, first));
    }

    private static byte[] encode(
            long epoch,
            long revision,
            boolean snapshot,
            List<ActionDefinition> upserts,
            List<ActionId> removals,
            boolean first) {
        return Wire.encode(
                new Wire.Manifest(
                        epoch, revision, snapshot && first, upserts, first ? removals : List.of()));
    }
}
