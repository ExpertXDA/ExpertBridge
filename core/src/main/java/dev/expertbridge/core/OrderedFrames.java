package dev.expertbridge.core;

import java.util.*;

/** Bounded authenticated transport reordering. Access only on the owning executor. */
public final class OrderedFrames {
    private static final int MAX_FRAMES = 128, MAX_BYTES = 2 * 1024 * 1024;
    private static final long GAP_TIMEOUT_MS = 1_500;
    private final NavigableMap<Long, InternalWire.Frame> pending = new TreeMap<>();
    private long received, gapSince = -1;
    private int bytes;
    private boolean gap;

    public long received() { return received; }
    public boolean takeGap() { boolean value = gap; gap = false; return value; }

    public List<InternalWire.Frame> offer(InternalWire.Frame frame, long now) {
        if (frame.sequence() <= received || pending.containsKey(frame.sequence())) return List.of();
        var result = new ArrayList<InternalWire.Frame>();
        if (received < Long.MAX_VALUE && frame.sequence() == received + 1) {
            received = frame.sequence(); result.add(frame); result.addAll(drain(now)); return result;
        }
        if (pending.size() >= MAX_FRAMES || bytes + frame.payload().length > MAX_BYTES) {
            result.addAll(skipGap(now));
        }
        if (frame.sequence() <= received || pending.containsKey(frame.sequence())) return result;
        pending.put(frame.sequence(), frame);
        bytes += frame.payload().length;
        result.addAll(drain(now));
        return result;
    }

    public List<InternalWire.Frame> expire(long now) {
        if (gapSince < 0 || (now >= gapSince && now - gapSince < GAP_TIMEOUT_MS)) return List.of();
        return skipGap(now);
    }

    private List<InternalWire.Frame> skipGap(long now) {
        if (pending.isEmpty()) return List.of();
        if (pending.firstKey() > received + 1) { received = pending.firstKey() - 1; gap = true; }
        return drain(now);
    }

    private List<InternalWire.Frame> drain(long now) {
        var result = new ArrayList<InternalWire.Frame>();
        while (received < Long.MAX_VALUE) {
            var frame = pending.remove(received + 1);
            if (frame == null) break;
            received = frame.sequence(); bytes -= frame.payload().length; result.add(frame);
        }
        if (pending.isEmpty()) gapSince = -1;
        else if (gapSince < 0 || !result.isEmpty()) gapSince = now;
        return result;
    }
}
