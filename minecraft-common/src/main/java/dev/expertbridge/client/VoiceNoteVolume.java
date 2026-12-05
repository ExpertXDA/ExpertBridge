package dev.expertbridge.client;

import dev.expertbridge.api.UiDocument;

final class VoiceNoteVolume {
    private static final String KEY = "media.voice-note-volume";
    private static volatile int volume = -1;

    private VoiceNoteVolume() { }

    static int percent() {
        int value = volume;
        if (value >= 0) return value;
        try {
            value = Math.clamp(Integer.parseInt(ClientUiPreferences.get(KEY, "100")), 0, 100);
        } catch (NumberFormatException ignored) {
            value = 100;
        }
        volume = value;
        return value;
    }

    static void set(String value) {
        volume = Math.clamp(Integer.parseInt(value), 0, 100);
        ClientUiPreferences.set(KEY, Integer.toString(volume));
    }

    static UiDocument.Numeric range() { return new UiDocument.Numeric(percent(), 0, 100, 1); }
}
