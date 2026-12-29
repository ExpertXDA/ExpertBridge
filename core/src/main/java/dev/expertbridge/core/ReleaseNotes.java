package dev.expertbridge.core;

/** Release descriptions are untrusted plain text. Never interpret links or formatting codes. */
public final class ReleaseNotes {
    private ReleaseNotes() {}

    public static String plain(String body) {
        if (body == null || body.isBlank()) return "";
        int end = Math.min(body.length(), 12_000);
        if (Character.isHighSurrogate(body.charAt(end - 1))) end--;
        String text = body.substring(0, end).replace("\r\n", "\n").replace('\r', '\n')
                .replace('\t', ' ').replaceAll("[\\p{Cc}&&[^\\n]]|\\p{Cf}|§", "")
                .replaceAll("(?m)^ {0,3}#{1,6} +", "")
                .replaceAll("(?m)^[-*] +", "• ")
                .replace("**", "").replace("\u0060", "")
                .replaceAll("\\n{3,}", "\n\n").strip();
        return end < body.length() ? text + "\n…" : text;
    }
}
