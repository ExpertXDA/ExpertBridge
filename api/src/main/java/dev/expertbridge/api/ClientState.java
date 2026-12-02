package dev.expertbridge.api;

public enum ClientState {
    UNKNOWN,
    NEGOTIATING,
    CONSENT_PENDING,
    ACTIVE,
    DENIED,
    INCOMPATIBLE,
    OUTDATED,
    NOT_DETECTED
}
