package dev.expertbridge.core;

import dev.expertbridge.api.UiDocument;

import java.util.*;

/** Revision guard for one negotiated UI session. Failed updates never change active state. */
public final class UiReplica {
    public enum Result {
        APPLIED,
        STALE_SESSION,
        STALE_REVISION,
        RESYNC_REQUIRED,
        CLOSED
    }

    private final UUID session;
    private long revision;
    private UiDocument document;
    private boolean closed;

    public UiReplica(UUID session, long revision, UiDocument document) {
        this.session = Objects.requireNonNull(session);
        if (revision < 1) throw new IllegalArgumentException("Revision must be positive");
        this.revision = revision;
        this.document = Objects.requireNonNull(document);
    }

    public synchronized Result replace(UUID session, long base, long next, UiDocument replacement) {
        Objects.requireNonNull(replacement);
        if (closed) return Result.CLOSED;
        if (!this.session.equals(session)) return Result.STALE_SESSION;
        if (next <= revision) return Result.STALE_REVISION;
        if (base != revision || next != base + 1) return Result.RESYNC_REQUIRED;
        if (replacement.surface() != document.surface())
            throw new IllegalArgumentException("UI surface changed within session");
        if (!replacement.template().equals(document.template()))
            throw new IllegalArgumentException("Template changed within session");
        document = replacement;
        revision = next;
        return Result.APPLIED;
    }

    public synchronized void close() {
        closed = true;
    }

    public synchronized long revision() {
        return revision;
    }

    public synchronized Optional<UiDocument> document() {
        return closed ? Optional.empty() : Optional.of(document);
    }
}
