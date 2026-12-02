package dev.expertbridge.client;

import java.io.*;
import java.util.Properties;

/** Generated from the actual Gradle version, shared by every loader adapter. */
public final class ClientBuild {
    public static final String VERSION = load();

    private ClientBuild() {}

    private static String load() {
        var properties = new Properties();
        try (var stream =
                ClientBuild.class.getResourceAsStream("/assets/expertbridge/build.properties")) {
            if (stream == null) return "0.0.0-unversioned";
            properties.load(stream);
            String version = properties.getProperty("version", "");
            dev.expertbridge.core.ModVersion.compare(version, version);
            return version;
        } catch (IOException | IllegalArgumentException e) {
            return "0.0.0-unversioned";
        }
    }
}
