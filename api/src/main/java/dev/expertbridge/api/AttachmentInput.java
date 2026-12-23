package dev.expertbridge.api;

import java.net.URI;
import java.util.Set;

/** One staged attachment slot. The endpoint returns the opaque accepted attachment ID as UTF-8 text. */
public record AttachmentInput(URI origin, String path, String bearer, long expiresAtMillis,
                              Set<MediaView.Format> formats, int maximumBytes) implements UiDocument.Control {
    public AttachmentInput {
        MediaView.requireOrigin(origin);
        MediaView.requireLease(path, bearer, expiresAtMillis);
        formats = Set.copyOf(formats);
        if (formats.isEmpty() || (formats.contains(MediaView.Format.WAV) || formats.contains(MediaView.Format.FILE)) && formats.size() != 1
                || maximumBytes < 1 || maximumBytes > MediaView.MAX_BYTES)
            throw new IllegalArgumentException("Invalid attachment limits");
    }

    public static boolean validId(String value) {
        return UiDocument.validOpaqueKey(value);
    }

    @Override public String toString() { return "AttachmentInput[formats=" + formats + ", maximumBytes=" + maximumBytes + "]"; }
}
