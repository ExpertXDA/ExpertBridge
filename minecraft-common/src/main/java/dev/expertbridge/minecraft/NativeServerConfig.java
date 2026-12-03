package dev.expertbridge.minecraft;

import dev.expertbridge.core.ModVersion;
import dev.expertbridge.core.OwnerOnlyFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

/** Native-server configuration and the defaults shared by the three loader adapters. */
final class NativeServerConfig {
    static final List<String> LOADERS = List.of("fabric", "forge", "neoforge");
    private static final String SECRET_PURPOSE = "backend relay configuration";

    private NativeServerConfig() {}

    static void load(Properties config, Path path) {
        config.setProperty("protocol.min", "1");
        config.setProperty("protocol.max", "1");
        config.setProperty("client.missing-client-policy", "WARN_AND_FALLBACK");
        config.setProperty("client.warning-once-per-network-session", "true");
        config.setProperty("limits.max-manifest-bytes", "65536");
        config.setProperty("proxy.enabled", "false");
        config.setProperty("proxy.shared-secret", "");
        config.setProperty("identity.network-id", "standalone");
        config.setProperty("identity.server-id", "survival");
        config.setProperty("client.minimum-version", ModVersion.DEFAULT_CLIENT_MINIMUM);
        config.setProperty("protocol.handshake-timeout-ms", "5000");
        config.setProperty("limits.max-actions-per-player", "128");
        config.setProperty("limits.max-input-events-per-second", "40");
        for (var l : LOADERS) config.setProperty("client.download-links." + l, "");

        try {
            path = path.toAbsolutePath().normalize();
            Files.createDirectories(path.getParent());
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS))
                OwnerOnlyFile.read(path, SECRET_PURPOSE, config::load);
            else {
                OwnerOnlyFile.create(
                        path,
                        SECRET_PURPOSE,
                        out -> config.store(out, "ExpertBridge server configuration"));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        if (!config.getProperty("protocol.min").equals("1")
                || !config.getProperty("protocol.max").equals("1")
                || !config.getProperty("client.missing-client-policy").equals("WARN_AND_FALLBACK"))
            throw new IllegalArgumentException(
                    "Supported protocol: 1; missing-client-policy: WARN_AND_FALLBACK");
    }
}
