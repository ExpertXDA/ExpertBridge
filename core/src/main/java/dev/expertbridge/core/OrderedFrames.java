package dev.expertbridge.core;

import java.util.*;

/** Bounded authenticated transport reordering. Access only on the owning executor. */
public final class OrderedFrames {
    private static final int MAX_FRAMES = 128, MAX_BYTES = 2 * 1024 * 1024;
    private static final long GAP_TIMEOUT_MS = 1_500;
    private final NavigableMap<Long, RetainedFrame> pending = new TreeMap<>();
    private long received, gapSince = -1;
    private int bytes;
    private boolean gap;

    public long received() { return received; }
    public boolean takeGap() { boolean value = gap; gap = false; return value; }

    public List<InternalWire.Frame> offer(InternalWire.Frame frame, long now) {
        var result = new ArrayList<InternalWire.Frame>();
        offer(frame, now, result::add, () -> {});
        return result;
    }

    /** Keeps {@code release} attached until the frame is delivered, rejected, or cleared. */
    public void offer(
            InternalWire.Frame frame,
            long now,
            java.util.function.Consumer<InternalWire.Frame> dispatch,
            Runnable release) {
        Objects.requireNonNull(frame);
        Objects.requireNonNull(dispatch);
        var retained = new RetainedFrame(frame, Objects.requireNonNull(release));
        List<RetainedFrame> ready;
        boolean consumed = false;
        try {
            ready = offer(retained, now);
            consumed = true;
        } finally {
            if (!consumed) retained.release();
        }
        deliver(ready, dispatch);
    }

    private List<RetainedFrame> offer(RetainedFrame retained, long now) {
        var frame = retained.frame;
        if (frame.sequence() <= received || pending.containsKey(frame.sequence())) {
            retained.release();
            return List.of();
        }
        var result = new ArrayList<RetainedFrame>();
        if (received < Long.MAX_VALUE && frame.sequence() == received + 1) {
            received = frame.sequence(); result.add(retained); result.addAll(drain(now)); return result;
        }
        if (pending.size() >= MAX_FRAMES || bytes + frame.payload().length > MAX_BYTES) {
            result.addAll(skipGap(now));
        }
        if (frame.sequence() <= received || pending.containsKey(frame.sequence())) {
            retained.release();
            return result;
        }
        pending.put(frame.sequence(), retained);
        bytes += frame.payload().length;
        result.addAll(drain(now));
        return result;
    }

    public List<InternalWire.Frame> expire(long now) {
        var result = new ArrayList<InternalWire.Frame>();
        expire(now, result::add);
        return result;
    }

    public void expire(
            long now, java.util.function.Consumer<InternalWire.Frame> dispatch) {
        Objects.requireNonNull(dispatch);
        deliver(expireRetained(now), dispatch);
    }

    private List<RetainedFrame> expireRetained(long now) {
        if (gapSince < 0 || (now >= gapSince && now - gapSince < GAP_TIMEOUT_MS)) return List.of();
        return skipGap(now);
    }

    /** Releases every frame still waiting for a missing sequence. */
    public void clear() {
        var retained = new ArrayList<>(pending.values());
        pending.clear();
        received = 0;
        gapSince = -1;
        bytes = 0;
        gap = false;
        throwIfFailed(releaseAll(retained, 0, null));
    }

    private List<RetainedFrame> skipGap(long now) {
        if (pending.isEmpty()) return List.of();
        if (pending.firstKey() > received + 1) { received = pending.firstKey() - 1; gap = true; }
        return drain(now);
    }

    private List<RetainedFrame> drain(long now) {
        var result = new ArrayList<RetainedFrame>();
        while (received < Long.MAX_VALUE) {
            var retained = pending.remove(received + 1);
            if (retained == null) break;
            var frame = retained.frame;
            received = frame.sequence(); bytes -= frame.payload().length; result.add(retained);
        }
        if (pending.isEmpty()) gapSince = -1;
        else if (gapSince < 0 || !result.isEmpty()) gapSince = now;
        return result;
    }

    private static void deliver(
            List<RetainedFrame> ready,
            java.util.function.Consumer<InternalWire.Frame> dispatch) {
        Throwable failure = null;
        int next = 0;
        for (; next < ready.size(); next++) {
            var retained = ready.get(next);
            try {
                dispatch.accept(retained.frame);
            } catch (RuntimeException | Error error) {
                failure = error;
            }
            try {
                retained.release();
            } catch (RuntimeException | Error error) {
                failure = suppress(failure, error);
            }
            if (failure != null) {
                next++;
                break;
            }
        }
        throwIfFailed(releaseAll(ready, next, failure));
    }

    private static Throwable releaseAll(
            List<RetainedFrame> retained, int from, Throwable failure) {
        for (int index = from; index < retained.size(); index++) {
            try {
                retained.get(index).release();
            } catch (RuntimeException | Error error) {
                failure = suppress(failure, error);
            }
        }
        return failure;
    }

    private static Throwable suppress(Throwable failure, Throwable error) {
        if (failure == null) return error;
        if (failure != error && failure.getSuppressed().length < 16) failure.addSuppressed(error);
        return failure;
    }

    private static void throwIfFailed(Throwable failure) {
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }

    private static final class RetainedFrame {
        final InternalWire.Frame frame;
        private final Runnable release;
        private boolean released;

        RetainedFrame(InternalWire.Frame frame, Runnable release) {
            this.frame = frame;
            this.release = release;
        }

        void release() {
            if (released) return;
            released = true;
            release.run();
        }
    }
}
