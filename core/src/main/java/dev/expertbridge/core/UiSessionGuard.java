package dev.expertbridge.core;

import java.util.*;

/** Bounded presentation tombstones: an in-flight snapshot must not reopen a dismissed session. */
public final class UiSessionGuard {
    private final Set<UUID> active = new HashSet<>();
    private final LinkedHashSet<UUID> closed = new LinkedHashSet<>();

    public boolean observe(UUID id) {
        Objects.requireNonNull(id);
        if (closed.contains(id) || !active.contains(id) && active.size() >= 256) return false;
        active.add(id);
        return true;
    }

    public boolean active(UUID id) {
        return active.contains(id);
    }

    public void close(UUID id) {
        active.remove(id);
        closed.add(id);
        while (closed.size() > 4096) closed.remove(closed.iterator().next());
    }

    public void reset() {
        for (var id : List.copyOf(active)) close(id);
    }

    public void disconnect() {
        active.clear();
        closed.clear();
    }
}
