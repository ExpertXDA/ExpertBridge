package dev.expertbridge.client;

import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.core.PhysicsInterpreter;
import java.util.HashSet;
import java.util.Set;

/** Per-session admission ledger for untrusted client-prediction modules. */
final class ClientPhysicsAdmission {
    static final int MAX_RESIDENT_MODULES = 64;
    static final long MAX_RESIDENT_CONTEXT_BYTES = 80L * 1024 * 1024;
    static final int MAX_SESSION_ATTEMPTS = 2 * MAX_RESIDENT_MODULES;
    static final long MAX_SESSION_BYTES = (long) MAX_SESSION_ATTEMPTS * PhysicsAbi.MAX_MODULE_BYTES;
    static final long MAX_SESSION_WORK = (long) MAX_SESSION_ATTEMPTS * PhysicsInterpreter.MAX_TICK_WORK;
    static final long PREPARATION_COOLDOWN_NANOS = 500_000_000L;

    private final Set<String> rejected = new HashSet<>();
    private int attempts, residentModules, reservedModules;
    private long bytes, work, residentContextBytes, reservedContextBytes, nextPreparation, generation;
    private boolean coolingDown;

    synchronized boolean rejected(String hash) { return rejected.contains(hash); }

    synchronized long generation() { return generation; }

    synchronized boolean canAdmit(int size) {
        return size > 0 && size <= PhysicsAbi.MAX_MODULE_BYTES
                && reservedContextBytes <= MAX_RESIDENT_CONTEXT_BYTES - residentContextBytes
                && residentModules + reservedModules < MAX_RESIDENT_MODULES
                && residentContextBytes + reservedContextBytes < MAX_RESIDENT_CONTEXT_BYTES
                && attempts < MAX_SESSION_ATTEMPTS
                && bytes <= MAX_SESSION_BYTES - size
                && work <= MAX_SESSION_WORK - PhysicsInterpreter.MAX_TICK_WORK;
    }

    synchronized boolean admit(String hash, int size) {
        if (rejected.contains(hash) || !canAdmit(size)) return false;
        attempts++;
        bytes += size;
        // Charge the full per-attempt allowance up front, including malformed and cheap failures.
        work += PhysicsInterpreter.MAX_TICK_WORK;
        return true;
    }

    synchronized void reject(String hash) {
        // Only admitted attempts reach this method, so the session attempt cap also bounds this set.
        if (rejected.size() < MAX_SESSION_ATTEMPTS) rejected.add(hash);
    }

    synchronized boolean preparationReady(long now) { return !coolingDown || now - nextPreparation >= 0; }

    synchronized void preparationStarted(long now) {
        coolingDown = true;
        nextPreparation = now + PREPARATION_COOLDOWN_NANOS;
    }

    synchronized boolean reserveContext(long expectedGeneration, long candidateContextBytes) {
        if (expectedGeneration != generation || candidateContextBytes <= 0
                || residentModules + reservedModules >= MAX_RESIDENT_MODULES
                || reservedContextBytes > MAX_RESIDENT_CONTEXT_BYTES - residentContextBytes
                || candidateContextBytes > MAX_RESIDENT_CONTEXT_BYTES - residentContextBytes - reservedContextBytes) return false;
        reservedModules++;
        reservedContextBytes += candidateContextBytes;
        return true;
    }

    synchronized void releaseContext(long candidateContextBytes) {
        if (reservedModules <= 0 || candidateContextBytes <= 0 || candidateContextBytes > reservedContextBytes)
            throw new IllegalStateException("Physics context reservation");
        reservedModules--;
        reservedContextBytes -= candidateContextBytes;
    }

    synchronized void commitContext(long candidateContextBytes) {
        releaseContext(candidateContextBytes);
        residentModules++;
        residentContextBytes += candidateContextBytes;
    }

    synchronized void reset() {
        rejected.clear();
        attempts = residentModules = reservedModules = 0;
        bytes = work = residentContextBytes = reservedContextBytes = nextPreparation = 0;
        coolingDown = false;
        generation++;
    }
}
