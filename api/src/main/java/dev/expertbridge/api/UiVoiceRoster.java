package dev.expertbridge.api;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** A passive HUD roster backed by the caller's existing voice session. */
public record UiVoiceRoster(UUID session, long elapsedSeconds, State microphone, State listening,
                            List<Member> members, UiPresentation style) implements UiDocument.Control {
    public static final int SCHEMA = 48;
    public static final int HEADER = 24, ROW_HEIGHT = 28, FOOTER = 14;

    public enum State { UNKNOWN, DISABLED, ENABLED }

    public record Member(UUID id, String name, boolean transmitting, boolean speaking) {
        public Member {
            Objects.requireNonNull(id);
            Objects.requireNonNull(name);
            if (name.isBlank() || name.length() > 32 || name.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid voice HUD member");
        }
    }

    public UiVoiceRoster {
        Objects.requireNonNull(session);
        Objects.requireNonNull(microphone);
        Objects.requireNonNull(listening);
        Objects.requireNonNull(style);
        members = List.copyOf(members);
        if (elapsedSeconds < 0 || members.isEmpty() || members.size() > 64
                || members.stream().map(Member::id).distinct().count() != members.size()
                || style.sounds() || style.extended() || style.scalePercent() != 100)
            throw new IllegalArgumentException("Invalid voice HUD snapshot");
    }

    public int visibleRows(int maxHeight) {
        int rows = Math.ceilDiv(members.size(), 2);
        if (HEADER + rows * ROW_HEIGHT <= maxHeight) return rows;
        return Math.clamp((maxHeight - HEADER - FOOTER) / ROW_HEIGHT, 0, rows);
    }

    public int height(int maxHeight) {
        int rows = visibleRows(maxHeight);
        return Math.min(maxHeight, HEADER + rows * ROW_HEIGHT + (rows * 2 < members.size() ? FOOTER : 0));
    }

    public static String formatTime(long seconds) {
        long hours = seconds / 3600, minutes = seconds / 60 % 60, rest = seconds % 60;
        return hours == 0 ? String.format(Locale.ROOT, "%02d:%02d", minutes, rest)
                : String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, rest);
    }
}
