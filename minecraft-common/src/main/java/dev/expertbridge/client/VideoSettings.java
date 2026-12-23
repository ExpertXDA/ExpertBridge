package dev.expertbridge.client;

import dev.expertbridge.core.H264AccessUnit;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Properties;
import net.minecraft.client.Minecraft;

final class VideoSettings {
    record Profile(int width, int height, int fps, int bytesPerSecond) { }

    private static final Profile LOW = new Profile(320, 180, 4, 90_000);
    static final Profile PREVIEW = new Profile(640, 360, 6, 240_000);

    private VideoSettings() { }

    static Profile profile(VideoCapture.Quality quality) {
        return switch (quality) {
            case LOW -> LOW;
            case PREVIEW -> PREVIEW;
            case STANDARD -> Config.STANDARD;
            case HIGH -> Config.HIGH;
        };
    }

    private static final class Config {
        private static final Properties VALUES = load();
        static final Profile STANDARD = profile("standard", 1280, 720, 30, 6_000);
        static final Profile HIGH = profile("high", 2560, 1440, 60, 18_000);

        private static Properties load() {
            var file = Minecraft.getInstance().gameDirectory.toPath().resolve("config/expertbridge/video.properties");
            var values = new Properties();
            try {
                if (Files.exists(file)) {
                    try (var in = Files.newInputStream(file)) { values.load(in); }
                } else {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, """
                            # Screen sharing profiles. Restart Minecraft after editing.
                            standard.width=1280
                            standard.height=720
                            standard.fps=30
                            standard.bitrate-kbps=6000
                            high.width=2560
                            high.height=1440
                            high.fps=60
                            high.bitrate-kbps=18000
                            """, java.nio.file.StandardOpenOption.CREATE_NEW);
                }
            } catch (IOException | IllegalArgumentException failure) {
                ClientBridge.recordError("Video settings: " + failure.getMessage());
            }
            return values;
        }

        private static Profile profile(String name, int width, int height, int fps, int bitrate) {
            return new Profile(number(name + ".width", width, 64, H264AccessUnit.MAX_WIDTH) & ~1,
                    number(name + ".height", height, 32, H264AccessUnit.MAX_HEIGHT) & ~1,
                    number(name + ".fps", fps, 1, 60),
                    number(name + ".bitrate-kbps", bitrate, 128, 22_000) * 125);
        }

        private static int number(String key, int fallback, int min, int max) {
            try {
                return Math.clamp(Integer.parseInt(VALUES.getProperty(key, Integer.toString(fallback)).strip()), min, max);
            } catch (NumberFormatException invalid) {
                return fallback;
            }
        }
    }
}
