package dev.expertbridge.client;

import dev.expertbridge.core.VisualQuality;
import java.nio.file.*;
import java.util.Properties;
import net.minecraft.client.Minecraft;

/** Local accessibility/quality settings, independent from server-owned effect state. */
public final class ArcaneVfxSettings {
    private ArcaneVfxSettings() {}
    private static VisualQuality.Profile profile = VisualQuality.Profile.HIGH;
    private static double detail = 1, brightness = 1;
    private static boolean loaded;
    private static Path file() { return Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge/arcane-vfx.properties"); }
    public static void reload() {
        var values = new Properties();
        if (Files.isRegularFile(file())) try (var input = Files.newInputStream(file())) { values.load(input); }
        catch (Exception error) { ClientBridge.recordError("VFX settings: " + error.getMessage()); }
        profile = VisualQuality.Profile.parse(values.getProperty("quality", "HIGH"));
        detail = number(values.getProperty("detail", "1"));
        brightness = Math.max(.15, number(values.getProperty("brightness", "1")));
        loaded = true;
    }
    private static double number(String value) {
        try { return VisualQuality.clamp(Double.parseDouble(value)); }
        catch (NumberFormatException invalid) { return 1; }
    }
    public static VisualQuality.Profile profile() { if (!loaded) reload(); return profile; }
    public static double detail() { profile(); return detail; }
    public static double brightness() { profile(); return brightness; }
    public static void profile(VisualQuality.Profile value) { profile = value; loaded = true; save(); }
    public static void detail(double value) { detail = VisualQuality.clamp(value); save(); }
    public static void brightness(double value) { brightness = Math.max(.15, VisualQuality.clamp(value)); save(); }
    private static void save() {
        var values = new Properties(); values.setProperty("quality", profile.name());
        values.setProperty("detail", Double.toString(detail)); values.setProperty("brightness", Double.toString(brightness));
        try {
            Files.createDirectories(file().getParent());
            Path pending = file().resolveSibling("arcane-vfx.properties.tmp");
            try (var output = Files.newOutputStream(pending)) { values.store(output,"Client VFX quality and accessibility"); }
            try { Files.move(pending,file(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(pending,file(),StandardCopyOption.REPLACE_EXISTING); }
        } catch (Exception error) { ClientBridge.recordError("VFX settings save: " + error.getMessage()); }
    }
}
