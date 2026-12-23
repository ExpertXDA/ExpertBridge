package dev.expertbridge.client;

import java.util.Locale;

final class FileAttachmentLabel {
    private FileAttachmentLabel() {}

    static String safeName(String supplied) {
        String name = supplied.replaceAll("[\\p{C}\\p{Zl}\\p{Zp}/\\\\<>:\"|?*]", "_").strip();
        if (name.matches("(?i)^(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:[. ].*|$)")) name = "_" + name;
        if (name.length() > 120) name = name.substring(0, Character.isHighSurrogate(name.charAt(119)) ? 119 : 120);
        name = name.replaceFirst("[. ]+$", "");
        return name.isBlank() ? "attachment" : name;
    }

    static String size(int bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KiB", bytes / 1024d);
        return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024d * 1024));
    }
}
