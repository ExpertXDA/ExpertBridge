package dev.expertbridge.client;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Local UI settings, shared by every server without exposing account or device information. */
public final class ClientUiPreferences {
    public static boolean reducedMotion() { return enabled(Option.REDUCE_MOTION); }
    enum Option { GLASS, REFRACTION, POINTER_HIGHLIGHT, REDUCE_MOTION, ANIMATED_IMAGES, OPTIONAL_CINEMATICS }
    private static Properties values;

    private ClientUiPreferences() {}
    private static Path file() { return Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge/ui.properties"); }

    private static Properties values() {
        if (values == null) {
            values = new Properties();
            if (Files.isRegularFile(file())) {
                try (var input = Files.newInputStream(file())) { values.load(input); }
                catch (IOException | IllegalArgumentException invalid) { ClientBridge.recordError("Unable to read Bridge UI preferences"); }
            }
        }
        return values;
    }

    static boolean enabled(Option option) {
        boolean defaultsOn = option == Option.GLASS || option == Option.REFRACTION
                || option == Option.POINTER_HIGHLIGHT || option == Option.OPTIONAL_CINEMATICS;
        return Boolean.parseBoolean(get(option.name(), Boolean.toString(defaultsOn)));
    }

    static void toggle(Option option) {
        set(option.name(), Boolean.toString(!enabled(option)));
    }

    static String get(String key, String fallback) { return values().getProperty(key, fallback); }

    static void set(String key, String value) {
        setAll(java.util.Map.of(key, value));
    }

    static void setAll(java.util.Map<String, String> settings) {
        values().putAll(settings);
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path pending = file.resolveSibling("ui.properties.tmp");
            try (var output = Files.newOutputStream(pending)) { values.store(output, "ExpertBridge UI preferences"); }
            try { Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException error) { ClientBridge.recordError("Unable to save Bridge UI preferences"); }
    }
}
