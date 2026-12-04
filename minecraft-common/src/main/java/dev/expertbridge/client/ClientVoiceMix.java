package dev.expertbridge.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Speech activity by channel and listener-local volume. Server packets never save preferences. */
final class ClientVoiceMix {
    private static final String VOLUMES = "media.voice-levels";
    private static final int LIMIT = 128;
    private static final long SPEAKING = 360_000_000L;
    private static final long RECENT = 30_000_000_000L;
    private static final LinkedHashMap<Speaker, Long> speech = new LinkedHashMap<>();
    private static volatile Map<UUID, Integer> levels = Map.of();
    private static boolean loaded;
    private static boolean dirty;

    record Speaker(UUID channel, UUID player) { }

    private ClientVoiceMix() { }

    static void load() {
        if (loaded) return;
        var saved = new LinkedHashMap<UUID, Integer>();
        for (String entry : ClientUiPreferences.get(VOLUMES, "").split(",", LIMIT + 1)) {
            if (saved.size() >= LIMIT) break;
            int separator = entry.indexOf('=');
            if (separator <= 0) continue;
            try {
                var player = UUID.fromString(entry.substring(0, separator));
                int level = Integer.parseInt(entry.substring(separator + 1));
                if (level >= 0 && level < 100) saved.put(player, level);
            } catch (IllegalArgumentException ignored) {
                // Invalid local entries fall back to the normal volume.
            }
        }
        levels = saved;
        loaded = true;
    }

    static int volume(UUID player) { return levels.getOrDefault(player, 100); }

    static void volume(UUID player, int percent) {
        load();
        percent = Math.clamp(percent, 0, 100);
        if (volume(player) == percent) return;
        var updated = new LinkedHashMap<>(levels);
        updated.remove(player);
        if (percent < 100) updated.put(player, percent);
        if (updated.size() > LIMIT) updated.remove(updated.firstEntry().getKey());
        levels = updated;
        dirty = true;
    }

    static void save() {
        if (!dirty) return;
        dirty = false;
        var value = new StringBuilder();
        levels.forEach((player, volume) -> value.append(player).append('=').append(volume).append(','));
        ClientUiPreferences.set(VOLUMES, value.toString());
    }

    static synchronized void heard(UUID channel, UUID player, long energy, int samples) {
        if (energy < 300L * 300L * samples) return;
        var speaker = new Speaker(channel, player);
        speech.remove(speaker);
        speech.put(speaker, System.nanoTime());
        if (speech.size() > LIMIT) speech.remove(speech.firstEntry().getKey());
    }

    static synchronized boolean speaking(Speaker speaker) {
        var time = speech.get(speaker);
        return time != null && System.nanoTime() - time < SPEAKING;
    }

    static synchronized java.util.List<Speaker> speakers(boolean activeOnly) {
        long now = System.nanoTime();
        long age = activeOnly ? SPEAKING : RECENT;
        return speech.reversed().entrySet().stream().filter(entry -> now - entry.getValue() < age)
                .map(Map.Entry::getKey).toList();
    }

    static synchronized void clear() { speech.clear(); }
}
