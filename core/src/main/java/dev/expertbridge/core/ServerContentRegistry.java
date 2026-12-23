package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ServerContentRegistry implements ContentRegistry {
    private final Thread thread = Thread.currentThread();
    private final Map<ActionId, Entry> entries = new HashMap<>();

    @Override
    public Optional<Entry> find(ActionId id) {
        checkThread();
        return Optional.ofNullable(entries.get(id));
    }

    @Override
    public List<Entry> entries() {
        checkThread();
        return entries.values().stream().sorted(Comparator.comparing(entry -> entry.id().value())).toList();
    }

    public Entry register(ActionId id, String owner, Kind kind, long revision) {
        checkThread();
        var entry = new Entry(id, owner, kind, revision);
        var previous = entries.get(id);
        if (previous != null && (previous.kind() != kind || !previous.owner().equalsIgnoreCase(owner)
                || previous.revision() >= revision)) {
            throw new IllegalArgumentException("Conflicting content ID or revision: " + id);
        }
        entries.put(id, entry);
        return entry;
    }

    public void remove(Entry entry) {
        checkThread();
        if (entries.get(entry.id()) == entry) entries.remove(entry.id());
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }
}
