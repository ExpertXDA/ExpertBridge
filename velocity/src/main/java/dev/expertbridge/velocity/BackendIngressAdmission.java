package dev.expertbridge.velocity;

import dev.expertbridge.core.Wire;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Thread-safe admission separating untrusted authentication work from verified relay capacity. */
final class BackendIngressAdmission {
    static final int MAX_PENDING_FRAMES = 512;
    static final long MAX_RETAINED_BYTES = (long) MAX_PENDING_FRAMES * Wire.MAX_BYTES;
    static final int MAX_PLAYER_PENDING_FRAMES = 128;
    static final long MAX_PLAYER_RETAINED_BYTES =
            (long) MAX_PLAYER_PENDING_FRAMES * Wire.MAX_BYTES;
    static final int MAX_CONNECTION_PENDING_FRAMES = 64;
    static final long MAX_CONNECTION_RETAINED_BYTES =
            (long) MAX_CONNECTION_PENDING_FRAMES * Wire.MAX_BYTES;

    static final int GLOBAL_RATE_PER_SECOND = 4096;
    static final int GLOBAL_RATE_BURST = GLOBAL_RATE_PER_SECOND * 2;
    static final int PLAYER_RATE_PER_SECOND = 1024;
    static final int PLAYER_RATE_BURST = PLAYER_RATE_PER_SECOND * 2;
    static final int CONNECTION_RATE_PER_SECOND = 512;
    static final int CONNECTION_RATE_BURST = CONNECTION_RATE_PER_SECOND * 2;
    static final int PRE_AUTH_GLOBAL_FRAME_RATE_PER_SECOND = GLOBAL_RATE_PER_SECOND;
    static final int PRE_AUTH_GLOBAL_FRAME_BURST = PRE_AUTH_GLOBAL_FRAME_RATE_PER_SECOND * 2;
    static final long PRE_AUTH_GLOBAL_BYTE_RATE_PER_SECOND =
            (long) CONNECTION_RATE_PER_SECOND * Wire.MAX_BYTES * 4;
    static final long PRE_AUTH_GLOBAL_BYTE_BURST = PRE_AUTH_GLOBAL_BYTE_RATE_PER_SECOND * 2;
    static final int PRE_AUTH_BACKEND_FRAME_RATE_PER_SECOND = PLAYER_RATE_PER_SECOND;
    static final int PRE_AUTH_BACKEND_FRAME_BURST = PRE_AUTH_BACKEND_FRAME_RATE_PER_SECOND * 2;
    static final long PRE_AUTH_BACKEND_BYTE_RATE_PER_SECOND =
            (long) CONNECTION_RATE_PER_SECOND * Wire.MAX_BYTES;
    static final long PRE_AUTH_BACKEND_BYTE_BURST = PRE_AUTH_BACKEND_BYTE_RATE_PER_SECOND * 2;
    static final int PRE_AUTH_CONNECTION_FRAME_RATE_PER_SECOND = CONNECTION_RATE_PER_SECOND;
    static final int PRE_AUTH_CONNECTION_FRAME_BURST =
            PRE_AUTH_CONNECTION_FRAME_RATE_PER_SECOND * 2;

    private final Map<UUID, PlayerState> players = new HashMap<>();
    private final Map<String, BackendState> backends = new HashMap<>();
    private final IdentityHashMap<Object, ConnectionState> connections = new IdentityHashMap<>();
    private final RateState preAuthGlobalFrames =
            new RateState(PRE_AUTH_GLOBAL_FRAME_BURST);
    private final RateState preAuthGlobalBytes =
            new RateState(PRE_AUTH_GLOBAL_BYTE_BURST);
    private int pendingFrames;
    private long retainedBytes;
    private double tokens = GLOBAL_RATE_BURST;
    private long lastRefillMillis;
    private long preAuthRejectedFrames;
    private long preAuthRejectedBytes;
    private long nextTransition;
    private boolean closed;

    synchronized long beginSwitch(UUID player) {
        return beginTransition(Objects.requireNonNull(player));
    }

    synchronized void completeSwitch(
            UUID player, long transition, String backend, Object connection) {
        Objects.requireNonNull(player);
        Objects.requireNonNull(backend);
        Objects.requireNonNull(connection);
        if (closed) return;
        var state = players.get(player);
        if (state == null || state.transition != transition) return;
        state.transition = 0;
        state.backend = backend;
        state.backendState = backends.computeIfAbsent(backend, ignored -> new BackendState());
        state.connection = connection;
        state.accepting = true;
    }

    synchronized void cancelSwitch(UUID player, long transition) {
        finishTransition(Objects.requireNonNull(player), transition);
    }

    synchronized long beginDisconnect(UUID player) {
        return beginTransition(Objects.requireNonNull(player));
    }

    synchronized void finishDisconnect(UUID player, long transition) {
        finishTransition(Objects.requireNonNull(player), transition);
    }

    synchronized boolean admitUnauthenticated(
            UUID player, String backend, Object connection, int bytes, long nowMillis) {
        Objects.requireNonNull(player);
        Objects.requireNonNull(backend);
        Objects.requireNonNull(connection);
        if (bytes < 0 || bytes > Wire.MAX_BYTES)
            throw new IllegalArgumentException("Invalid backend payload size");
        if (closed) return false;

        var playerState = players.get(player);
        if (playerState == null
                || !playerState.accepting
                || playerState.connection != connection
                || !backend.equals(playerState.backend)
                || playerState.backendState == null) return false;
        var backendState = playerState.backendState;
        var connectionState = connections.get(connection);
        boolean newConnection = connectionState == null;
        if (newConnection) connectionState = new ConnectionState(playerState, backendState);
        else if (!connectionState.accepting
                || connectionState.player != playerState
                || connectionState.backend != backendState) return false;

        refill(
                preAuthGlobalFrames,
                nowMillis,
                PRE_AUTH_GLOBAL_FRAME_RATE_PER_SECOND,
                PRE_AUTH_GLOBAL_FRAME_BURST);
        refill(
                preAuthGlobalBytes,
                nowMillis,
                PRE_AUTH_GLOBAL_BYTE_RATE_PER_SECOND,
                PRE_AUTH_GLOBAL_BYTE_BURST);
        refill(
                backendState.preAuthFrames,
                nowMillis,
                PRE_AUTH_BACKEND_FRAME_RATE_PER_SECOND,
                PRE_AUTH_BACKEND_FRAME_BURST);
        refill(
                backendState.preAuthBytes,
                nowMillis,
                PRE_AUTH_BACKEND_BYTE_RATE_PER_SECOND,
                PRE_AUTH_BACKEND_BYTE_BURST);
        refill(
                connectionState.preAuthFrames,
                nowMillis,
                PRE_AUTH_CONNECTION_FRAME_RATE_PER_SECOND,
                PRE_AUTH_CONNECTION_FRAME_BURST);
        if (preAuthGlobalFrames.tokens < 1
                || preAuthGlobalBytes.tokens < bytes
                || backendState.preAuthFrames.tokens < 1
                || backendState.preAuthBytes.tokens < bytes
                || connectionState.preAuthFrames.tokens < 1)
            return rejectPreAuth(bytes);
        if (newConnection) connections.put(connection, connectionState);
        preAuthGlobalFrames.tokens -= 1;
        preAuthGlobalBytes.tokens -= bytes;
        backendState.preAuthFrames.tokens -= 1;
        backendState.preAuthBytes.tokens -= bytes;
        connectionState.preAuthFrames.tokens -= 1;
        return true;
    }

    synchronized Lease acquireAuthenticated(
            UUID player, Object connection, int bytes, long nowMillis) {
        Objects.requireNonNull(player);
        Objects.requireNonNull(connection);
        if (bytes < 0 || bytes > Wire.MAX_BYTES)
            throw new IllegalArgumentException("Invalid backend payload size");
        if (closed) return null;

        var playerState = players.get(player);
        if (playerState == null
                || !playerState.accepting
                || playerState.connection != connection) return null;
        var connectionState = connections.get(connection);
        if (connectionState == null
                || !connectionState.accepting
                || connectionState.player != playerState) return null;

        refillGlobal(nowMillis);
        refill(playerState, nowMillis, PLAYER_RATE_PER_SECOND, PLAYER_RATE_BURST);
        refill(connectionState, nowMillis, CONNECTION_RATE_PER_SECOND, CONNECTION_RATE_BURST);
        if (tokens < 1 || playerState.tokens < 1 || connectionState.tokens < 1) return null;
        if (pendingFrames >= MAX_PENDING_FRAMES
                || playerState.pendingFrames >= MAX_PLAYER_PENDING_FRAMES
                || connectionState.pendingFrames >= MAX_CONNECTION_PENDING_FRAMES
                || bytes > MAX_RETAINED_BYTES - retainedBytes
                || bytes > MAX_PLAYER_RETAINED_BYTES - playerState.retainedBytes
                || bytes > MAX_CONNECTION_RETAINED_BYTES - connectionState.retainedBytes)
            return null;

        tokens -= 1;
        playerState.tokens -= 1;
        connectionState.tokens -= 1;
        pendingFrames++;
        retainedBytes += bytes;
        playerState.pendingFrames++;
        playerState.retainedBytes += bytes;
        connectionState.pendingFrames++;
        connectionState.retainedBytes += bytes;
        return new Lease(this, player, connection, playerState, connectionState, bytes);
    }

    synchronized void shutdown() {
        closed = true;
        players.clear();
        backends.clear();
        connections.clear();
        pendingFrames = 0;
        retainedBytes = 0;
    }

    synchronized int pendingFrames() {
        return pendingFrames;
    }

    synchronized long retainedBytes() {
        return retainedBytes;
    }

    synchronized PreAuthMetrics preAuthMetrics() {
        return new PreAuthMetrics(preAuthRejectedFrames, preAuthRejectedBytes);
    }

    private long beginTransition(UUID player) {
        if (closed) return 0;
        var state = players.computeIfAbsent(player, ignored -> new PlayerState());
        state.accepting = false;
        state.backend = null;
        state.backendState = null;
        state.connection = null;
        for (var iterator = connections.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (entry.getValue().player != state) continue;
            entry.getValue().accepting = false;
            if (entry.getValue().pendingFrames == 0) iterator.remove();
        }
        long transition = ++nextTransition;
        if (transition == 0) transition = ++nextTransition;
        state.transition = transition;
        return transition;
    }

    private void finishTransition(UUID player, long transition) {
        if (closed) return;
        var state = players.get(player);
        if (state == null || state.transition != transition) return;
        state.transition = 0;
        state.accepting = false;
        state.backend = null;
        state.backendState = null;
        state.connection = null;
        if (state.pendingFrames == 0) players.remove(player, state);
    }

    private boolean rejectPreAuth(int bytes) {
        preAuthRejectedFrames = saturatedAdd(preAuthRejectedFrames, 1);
        preAuthRejectedBytes = saturatedAdd(preAuthRejectedBytes, bytes);
        return false;
    }

    private static long saturatedAdd(long value, long increment) {
        return increment > Long.MAX_VALUE - value ? Long.MAX_VALUE : value + increment;
    }

    private void refillGlobal(long nowMillis) {
        if (nowMillis <= lastRefillMillis) return;
        long elapsed = nowMillis - lastRefillMillis;
        tokens = Math.min(GLOBAL_RATE_BURST, tokens + (double) elapsed * GLOBAL_RATE_PER_SECOND / 1000);
        lastRefillMillis = nowMillis;
    }

    private static void refill(
            RateState state, long nowMillis, long refillPerSecond, long capacity) {
        if (nowMillis <= state.lastRefillMillis) return;
        long elapsed = nowMillis - state.lastRefillMillis;
        state.tokens =
                Math.min(capacity, state.tokens + (double) elapsed * refillPerSecond / 1000);
        state.lastRefillMillis = nowMillis;
    }

    private synchronized void release(Lease lease) {
        if (lease.released) return;
        lease.released = true;
        if (closed) return;
        if (pendingFrames < 1
                || retainedBytes < lease.bytes
                || lease.playerState.pendingFrames < 1
                || lease.playerState.retainedBytes < lease.bytes
                || lease.connectionState.pendingFrames < 1
                || lease.connectionState.retainedBytes < lease.bytes)
            throw new IllegalStateException("Backend ingress accounting mismatch");

        pendingFrames--;
        retainedBytes -= lease.bytes;
        lease.playerState.pendingFrames--;
        lease.playerState.retainedBytes -= lease.bytes;
        lease.connectionState.pendingFrames--;
        lease.connectionState.retainedBytes -= lease.bytes;
        if (!lease.connectionState.accepting && lease.connectionState.pendingFrames == 0)
            connections.remove(lease.connection, lease.connectionState);
        if (!lease.playerState.accepting
                && lease.playerState.transition == 0
                && lease.playerState.pendingFrames == 0)
            players.remove(lease.player, lease.playerState);
    }

    static final class Lease implements AutoCloseable {
        private final BackendIngressAdmission owner;
        private final UUID player;
        private final Object connection;
        private final PlayerState playerState;
        private final ConnectionState connectionState;
        private final int bytes;
        private boolean released;

        private Lease(
                BackendIngressAdmission owner,
                UUID player,
                Object connection,
                PlayerState playerState,
                ConnectionState connectionState,
                int bytes) {
            this.owner = owner;
            this.player = player;
            this.connection = connection;
            this.playerState = playerState;
            this.connectionState = connectionState;
            this.bytes = bytes;
        }

        @Override
        public void close() {
            owner.release(this);
        }
    }

    record PreAuthMetrics(long rejectedFrames, long rejectedBytes) {}

    private static class RateState {
        double tokens;
        long lastRefillMillis;

        RateState(double tokens) {
            this.tokens = tokens;
        }
    }

    private static final class PlayerState extends RateState {
        int pendingFrames;
        long retainedBytes;
        long transition;
        String backend;
        BackendState backendState;
        Object connection;
        boolean accepting;

        PlayerState() {
            super(PLAYER_RATE_BURST);
        }
    }

    private static final class BackendState {
        final RateState preAuthFrames = new RateState(PRE_AUTH_BACKEND_FRAME_BURST);
        final RateState preAuthBytes = new RateState(PRE_AUTH_BACKEND_BYTE_BURST);
    }

    private static final class ConnectionState extends RateState {
        final PlayerState player;
        final BackendState backend;
        final RateState preAuthFrames = new RateState(PRE_AUTH_CONNECTION_FRAME_BURST);
        int pendingFrames;
        long retainedBytes;
        boolean accepting = true;

        ConnectionState(PlayerState player, BackendState backend) {
            super(CONNECTION_RATE_BURST);
            this.player = player;
            this.backend = backend;
        }
    }
}
