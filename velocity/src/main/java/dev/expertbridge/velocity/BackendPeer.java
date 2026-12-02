package dev.expertbridge.velocity;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.core.OrderedFrames;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

final class BackendPeer {
    String backend;
    UUID challenge;
    UUID token = UUID.randomUUID();
    long sent, epoch;
    final OrderedFrames incoming = new OrderedFrames();
    boolean synced;
    Set<ActionId> ids = new HashSet<>();

    BackendPeer(String backend) {
        this.backend = backend;
    }
}
