package dev.expertbridge.api;

import java.net.URI;
import java.util.Objects;

/** An immutable, scoped image lease. Byte delivery is outside the Minecraft protocol. */
public record MediaView(URI origin, Ref content, String fallback, boolean animate)
        implements UiDocument.Control {
    public static final int PINNED_HTTPS_SCHEMA = 38;
    public static final int FILE_SCHEMA = 44;
    public static final String FILE_NAME_HEADER = "X-Bridge-File-Name";
    public static final String VOICE_VOLUME = "bridge.media.voice-note-volume/1";
    public static final String PREVIEW_BUTTON = "bridge.media/preview-button/1";
    private static final String PIN_PREFIX = "spki-";
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    public static final int MAX_PIXELS = 4 * 1024 * 1024;

    public MediaView {
        requireOrigin(origin);
        Objects.requireNonNull(content);
        Objects.requireNonNull(fallback);
        if (fallback.isBlank() || fallback.length() > 192) throw new IllegalArgumentException("Invalid media fallback");
    }

    static void requireOrigin(URI origin) {
        Objects.requireNonNull(origin);
        if (!"https".equals(origin.getScheme()) || origin.getHost() == null
                || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                || origin.getRawFragment() != null && !origin.getRawFragment().matches(PIN_PREFIX + "[0-9a-f]{64}")
                || !origin.getRawPath().isEmpty() || origin.getPort() == 0 || origin.getPort() > 65535
                || origin.toString().length() > 255)
            throw new IllegalArgumentException("Expected a canonical HTTPS origin");
    }

    /** Returns the optional SHA-256 pin for the leaf public key. It is never sent over HTTP. */
    public static String httpsPin(URI origin) {
        requireOrigin(origin);
        return origin.getRawFragment() == null ? "" : origin.getRawFragment().substring(PIN_PREFIX.length());
    }

    /** Binds a server-supplied public key pin to a media origin for clients with UI schema 38. */
    public static URI pinnedHttpsOrigin(URI origin, String pin) {
        requireOrigin(origin);
        if (origin.getRawFragment() != null || pin == null || !pin.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid media HTTPS pin");
        var pinned = URI.create(origin.toString() + "#" + PIN_PREFIX + pin);
        requireOrigin(pinned);
        return pinned;
    }

    static void requireLease(String path, String bearer, long expiry) {
        if (path == null || !path.matches("(?:/[a-zA-Z0-9_~-][a-zA-Z0-9_.~-]{0,95}){1,8}") || path.length() > 384)
            throw new IllegalArgumentException("Invalid media path");
        if (bearer == null || !bearer.matches("[a-zA-Z0-9._~-]{16,512}") || expiry < 1)
            throw new IllegalArgumentException("Invalid media lease");
    }

    public enum Format {
        PNG("image/png"), JPEG("image/jpeg"), WEBP("image/webp"), GIF("image/gif"), WAV("audio/wav"),
        FILE("application/octet-stream");
        private final String mime;
        Format(String mime) { this.mime = mime; }
        public String mime() { return mime; }
    }

    public record Ref(String id, Format format, String sha256, int width, int height, int bytes,
                      long expiresAtMillis, String path, String bearer) {
        public Ref {
            UiDocument.requireOpaqueKey(id);
            Objects.requireNonNull(format);
            if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid media hash");
            boolean dimensions = format == Format.WAV || format == Format.FILE ? width == 0 && height == 0
                    : width > 0 && height > 0 && width <= 4096 && height <= 4096 && (long) width * height <= MAX_PIXELS;
            if (!dimensions || bytes < 1 || bytes > MAX_BYTES || expiresAtMillis < 1)
                throw new IllegalArgumentException("Invalid media limits");
            requireLease(path, bearer, expiresAtMillis);
        }

        @Override public String toString() { return "MediaRef[id=" + id + ", format=" + format + "]"; }
    }
}
