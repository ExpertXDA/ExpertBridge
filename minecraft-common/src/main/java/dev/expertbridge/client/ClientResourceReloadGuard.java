package dev.expertbridge.client;

/** Counts Bridge-requested native apply and recovery work within a network connection. */
final class ClientResourceReloadGuard {
    static final int MAX_RELOADS = 18;
    static final long MIN_INTERVAL_NANOS = 1_000_000_000L;
    private int remaining = MAX_RELOADS;
    private long nextReload;
    private boolean started;

    boolean reserve() {
        if (remaining < 2) return false;
        remaining -= 2;
        return true;
    }

    long delay(long now) {
        return started ? Math.max(0, nextReload - now) : 0;
    }

    void started(long now) {
        started = true;
        nextReload = now + MIN_INTERVAL_NANOS;
    }

    void applied() {
        remaining = Math.min(MAX_RELOADS, remaining + 1);
    }

    void connectionOpened() {
        remaining = MAX_RELOADS;
    }
}
