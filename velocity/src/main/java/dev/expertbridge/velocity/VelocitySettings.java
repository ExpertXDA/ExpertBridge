package dev.expertbridge.velocity;

import dev.expertbridge.core.InternalWire;
import dev.expertbridge.core.ModVersion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

final class VelocitySettings {
    private final Properties values;
    private final String secret;

    private VelocitySettings(Properties values, String secret) {
        this.values = values;
        this.secret = secret;
    }

    Properties values() {
        return values;
    }

    String secret() {
        return secret;
    }

    static VelocitySettings load(Path directory) {
        try {
            Files.createDirectories(directory);
            Path path = directory.resolve("config.properties");
            var config = new Properties();
            config.setProperty("protocol.min", "1");
            config.setProperty("protocol.max", "1");
            config.setProperty("limits.max-manifest-bytes", "65536");
            config.setProperty("client.missing-client-policy", "WARN_AND_FALLBACK");
            config.setProperty("client.warning-once-per-network-session", "true");
            config.setProperty("identity.network-id", "standalone");
            config.setProperty("client.minimum-version", ModVersion.DEFAULT_CLIENT_MINIMUM);
            config.setProperty("protocol.handshake-timeout-ms", "5000");
            config.setProperty("limits.max-actions-per-player", "128");
            config.setProperty("limits.max-input-events-per-second", "40");
            for (var loader : List.of("fabric", "forge", "neoforge"))
                config.setProperty("client.download-links." + loader, "");
            if (Files.exists(path))
                try (var in = Files.newInputStream(path)) {
                    config.load(in);
                }
            else {
                byte[] key = new byte[32];
                new java.security.SecureRandom().nextBytes(key);
                config.setProperty("proxy.shared-secret", Base64.getEncoder().encodeToString(key));
                try (var out = Files.newOutputStream(path)) {
                    config.store(
                            out,
                            "Copy proxy.shared-secret into trusted backend configs. Never distribute it to clients.");
                }
            }
            if (!config.getProperty("protocol.min").equals("1")
                    || !config.getProperty("protocol.max").equals("1")
                    || !config.getProperty("client.missing-client-policy")
                            .equals("WARN_AND_FALLBACK"))
                throw new IllegalArgumentException(
                        "Supported protocol: 1; missing-client-policy: WARN_AND_FALLBACK");
            String secret =
                    Objects.requireNonNull(
                            config.getProperty("proxy.shared-secret"),
                            "Configure proxy.shared-secret");
            new InternalWire(secret, "validation");
            return new VelocitySettings(config, secret);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
