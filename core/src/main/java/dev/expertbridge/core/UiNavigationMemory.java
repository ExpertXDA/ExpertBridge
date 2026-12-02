package dev.expertbridge.core;

import java.util.*;

/** Bounded connection-local visual memory. Never stores callbacks, pending actions or item data. */
public final class UiNavigationMemory {
    public record Focus(
            String key, String text, int cursor, int highlight, int display, double scroll) {
        public Focus {
            Objects.requireNonNull(text);
            if (key == null
                    || !key.matches("[a-zA-Z0-9_.-]{1,96}")
                    || text.length() > 4096
                    || cursor < 0
                    || highlight < 0
                    || display < 0
                    || cursor > 4096
                    || highlight > 4096
                    || display > 4096
                    || !Double.isFinite(scroll)
                    || scroll < 0
                    || scroll > 33554432)
                throw new IllegalArgumentException("Invalid local focus state");
        }
    }

    public record State(Map<String, Integer> offsets, Optional<Focus> focus) {
        public State {
            offsets = Map.copyOf(offsets);
            Objects.requireNonNull(focus);
        }
    }

    private record Entry(State state, long touched) {}

    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private static final long TTL = 600000;

    public void remember(String template, Map<String, Integer> offsets, Focus focus, long now) {
        expire(now);
        var bounded = new LinkedHashMap<String, Integer>();
        for (var entry : offsets.entrySet())
            if (entry.getKey().matches("[a-zA-Z0-9_.-]{1,96}")
                    && entry.getValue() != null
                    && entry.getValue() >= 0
                    && entry.getValue() <= 33554432) {
                bounded.put(entry.getKey(), entry.getValue());
                if (bounded.size() == 128) break;
            }
        entries.remove(template);
        entries.put(template, new Entry(new State(bounded, Optional.ofNullable(focus)), now));
        while (entries.size() > 32) entries.remove(entries.keySet().iterator().next());
    }

    public Optional<State> restore(String template, Set<String> currentKeys, long now) {
        expire(now);
        var entry = entries.get(template);
        if (entry == null) return Optional.empty();
        var offsets = new HashMap<String, Integer>();
        entry.state()
                .offsets()
                .forEach(
                        (key, value) -> {
                            if (currentKeys.contains(key)) offsets.put(key, value);
                        });
        return Optional.of(
                new State(
                        offsets, entry.state().focus().filter(f -> currentKeys.contains(f.key()))));
    }

    private void expire(long now) {
        entries.entrySet()
                .removeIf(e -> now < e.getValue().touched() || now - e.getValue().touched() > TTL);
    }

    public void clear() {
        entries.clear();
    }

    public int size() {
        return entries.size();
    }
}
