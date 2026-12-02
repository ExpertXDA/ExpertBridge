package dev.expertbridge.core;

import java.util.ArrayDeque;

/** Global per-player sliding-second limits, shared across namespace owners. */
final class ClientNoticeBudget {
    static final int MAX_NOTICES = 4, MAX_BYTES = 16384;
    private record Entry(long time, int bytes) {}
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private int bytes;
    boolean take(long now, int size) {
        while (!entries.isEmpty() && now - entries.getFirst().time() >= 1000)
            bytes -= entries.removeFirst().bytes();
        if (size < 0 || size > ClientNoticeWire.MAX_PACKET || entries.size() >= MAX_NOTICES
                || bytes + size > MAX_BYTES) return false;
        entries.addLast(new Entry(now, size)); bytes += size;
        return true;
    }
}
