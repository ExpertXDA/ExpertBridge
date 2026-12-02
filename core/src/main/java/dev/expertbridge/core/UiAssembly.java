package dev.expertbridge.core;

import java.io.*;
import java.util.*;

/** Ordered, bounded chunk assembly. Expiration discards partial trees, never activates them. */
public final class UiAssembly {
    private UUID session;
    private long revision, started;
    private int total, next;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    public void discard(UUID id) {
        if (id.equals(session)) reset();
    }

    public void reset() {
        session = null;
        bytes.reset();
        next = 0;
    }

    public Optional<UiWire.Snapshot> accept(Wire.UiChunk c, long now) {
        if (session != null && now - started >= 10000) reset();
        if (c.index() == 0) {
            reset();
            session = c.session();
            revision = c.revision();
            total = c.total();
            started = now;
        }
        if (!c.session().equals(session)
                || c.revision() != revision
                || c.total() != total
                || c.index() != next
                || bytes.size() + c.bytes().length > UiWire.MAX_BYTES) {
            reset();
            return Optional.empty();
        }
        bytes.writeBytes(c.bytes());
        next++;
        if (next != total) return Optional.empty();
        try {
            var result = UiWire.decode(bytes.toByteArray());
            if (!result.session().equals(session)
                    || result.revision() != revision
                    || result.epoch() != c.epoch()) return Optional.empty();
            return Optional.of(result);
        } finally {
            reset();
        }
    }
}
