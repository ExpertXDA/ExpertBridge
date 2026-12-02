package dev.expertbridge.core;

import dev.expertbridge.api.UiDocument;

/** Client capability fallback for peers that predate explicit UI acknowledgements. */
public final class UiNegotiation {
    private int candidate, selected;
    private long announcedAt;

    public int begin(long now) { return begin(now, UiDocument.SCHEMA); }

    public int begin(long now, int maximumSchema) {
        candidate = Math.clamp(maximumSchema, UiDocument.MIN_SCHEMA, UiDocument.SCHEMA);
        selected = 0;
        announcedAt = now;
        return candidate;
    }

    public int fallback(long now) {
        if (selected != 0 || candidate <= UiDocument.MIN_SCHEMA || now - announcedAt < 400)
            return 0;
        announcedAt = now;
        return --candidate;
    }

    public boolean acknowledge(int schema) {
        if (candidate == 0 || schema < UiDocument.MIN_SCHEMA || schema > UiDocument.SCHEMA)
            return false;
        selected = Math.max(selected, schema);
        return true;
    }

    public void reset() {
        candidate = selected = 0;
        announcedAt = 0;
    }

    public int selected() {
        return selected;
    }
}
