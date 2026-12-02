package dev.expertbridge.velocity;

import dev.expertbridge.core.Wire;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Thread-safe admission acquired before a client payload is copied onto the proxy executor. */
final class ClientIngressAdmission {
    static final int MAX_PENDING_FRAMES = 512;
    static final long MAX_RETAINED_BYTES = (long) MAX_PENDING_FRAMES * Wire.MAX_BYTES;
    static final int MAX_PLAYER_PENDING_FRAMES = 128;
    static final long MAX_PLAYER_RETAINED_BYTES =
            (long) MAX_PLAYER_PENDING_FRAMES * Wire.MAX_BYTES;

    private static final int FRAME_RATE_MULTIPLIER = 3;
    private static final int TOKEN_BURST_WINDOWS = 2;

    private final Map<UUID, PlayerState> players = new HashMap<>();
    private final int refillPerSecond;
    private final int tokenCapacity;
    private int pendingFrames;
    private long retainedBytes;
    private boolean closed;

    ClientIngressAdmission(int configuredInputRate) {
        if (configuredInputRate < 1 || configuredInputRate > 1000)
            throw new IllegalArgumentException("Invalid client ingress rate");
        refillPerSecond = Math.multiplyExact(configuredInputRate, FRAME_RATE_MULTIPLIER);
        tokenCapacity = Math.multiplyExact(refillPerSecond, TOKEN_BURST_WINDOWS);
    }

    synchronized Lease acquire(UUID player, int bytes, long nowMillis) {
        Objects.requireNonNull(player);
        if (bytes < 0 || bytes > Wire.MAX_BYTES)
            throw new IllegalArgumentException("Invalid client payload size");
        if (closed) return null;

        var state = players.computeIfAbsent(player, ignored -> new PlayerState(tokenCapacity, nowMillis));
        refill(state, nowMillis);
        if (!state.accepting || state.tokens < 1) return null;
        if (state.pendingFrames >= MAX_PLAYER_PENDING_FRAMES
                || pendingFrames >= MAX_PENDING_FRAMES
                || bytes > MAX_PLAYER_RETAINED_BYTES - state.retainedBytes
                || bytes > MAX_RETAINED_BYTES - retainedBytes) return null;

        state.tokens -= 1;
        state.pendingFrames++;
        state.retainedBytes += bytes;
        pendingFrames++;
        retainedBytes += bytes;
        return new Lease(this, player, bytes);
    }

    synchronized void beginDisconnect(UUID player) {
        Objects.requireNonNull(player);
        if (closed) return;
        players.computeIfAbsent(player, ignored -> new PlayerState(0, 0)).accepting = false;
    }

    synchronized void finishDisconnect(UUID player) {
        var state = players.get(Objects.requireNonNull(player));
        if (state == null) return;
        state.accepting = false;
        state.removeWhenReleased = true;
        if (state.pendingFrames == 0) players.remove(player, state);
    }

    synchronized void shutdown() {
        closed = true;
        players.clear();
        pendingFrames = 0;
        retainedBytes = 0;
    }

    synchronized int pendingFrames() {
        return pendingFrames;
    }

    synchronized long retainedBytes() {
        return retainedBytes;
    }

    private void refill(PlayerState state, long nowMillis) {
        if (nowMillis <= state.lastRefillMillis) return;
        long elapsed = nowMillis - state.lastRefillMillis;
        state.tokens =
                Math.min(
                        tokenCapacity,
                        state.tokens + (double) elapsed * refillPerSecond / 1000);
        state.lastRefillMillis = nowMillis;
    }

    private synchronized void release(Lease lease) {
        if (lease.released) return;
        lease.released = true;
        if (closed) return;
        var state = players.get(lease.player);
        if (state == null || state.pendingFrames < 1 || state.retainedBytes < lease.bytes)
            throw new IllegalStateException("Client ingress accounting mismatch");
        state.pendingFrames--;
        state.retainedBytes -= lease.bytes;
        pendingFrames--;
        retainedBytes -= lease.bytes;
        if (state.removeWhenReleased && state.pendingFrames == 0)
            players.remove(lease.player, state);
    }

    static final class Lease implements AutoCloseable {
        private final ClientIngressAdmission owner;
        private final UUID player;
        private final int bytes;
        private boolean released;

        private Lease(ClientIngressAdmission owner, UUID player, int bytes) {
            this.owner = owner;
            this.player = player;
            this.bytes = bytes;
        }

        @Override
        public void close() {
            owner.release(this);
        }
    }

    private static final class PlayerState {
        double tokens;
        long lastRefillMillis;
        int pendingFrames;
        long retainedBytes;
        boolean accepting = true;
        boolean removeWhenReleased;

        PlayerState(double tokens, long lastRefillMillis) {
            this.tokens = tokens;
            this.lastRefillMillis = lastRefillMillis;
        }
    }
}
