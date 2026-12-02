package dev.expertbridge.api;

import java.util.Optional;

/** Native-loader service access. Lifecycle belongs to the server adapter. Use on server thread only. */
public final class BridgeServices {
    private static volatile ExpertBridgeApi service;

    private BridgeServices() {}

    public static ExpertBridgeApi require() {
        return current()
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "ExpertBridge server service is not running"));
    }

    public static Optional<ExpertBridgeApi> current() {
        return Optional.ofNullable(service);
    }

    public static void install(ExpertBridgeApi api) {
        if (service != null)
            throw new IllegalStateException("ExpertBridge service already installed");
        service = java.util.Objects.requireNonNull(api);
    }

    public static void remove(ExpertBridgeApi api) {
        if (service == api) service = null;
    }
}
