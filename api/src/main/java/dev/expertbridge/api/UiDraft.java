package dev.expertbridge.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/** A window editor whose contents are sent only by an explicit submit gesture. */
public record UiDraft(String scope, int maxUtf8Bytes, int maxCodePoints, boolean enterSubmits,
                      String replyTo, List<String> stagedAttachments) implements UiDocument.Control {
    public UiDraft {
        UiDocument.requireOpaqueKey(scope);
        Objects.requireNonNull(replyTo);
        if (!replyTo.isEmpty()) UiDocument.requireOpaqueKey(replyTo);
        stagedAttachments = List.copyOf(stagedAttachments);
        if (stagedAttachments.size() > 8 || stagedAttachments.stream().distinct().count() != stagedAttachments.size())
            throw new IllegalArgumentException("Invalid attachment references");
        stagedAttachments.forEach(UiDocument::requireOpaqueKey);
        if (maxUtf8Bytes < 1 || maxUtf8Bytes > 4094 || maxCodePoints < 1 || maxCodePoints > 2047)
            throw new IllegalArgumentException("Invalid draft limits");
    }

    public boolean accepts(String text) {
        return (!text.isBlank() || !stagedAttachments.isEmpty())
                && text.length() <= maxCodePoints * 2
                && text.codePointCount(0, text.length()) <= maxCodePoints
                && StandardCharsets.UTF_8.newEncoder().canEncode(text)
                && text.getBytes(StandardCharsets.UTF_8).length <= maxUtf8Bytes
                && text.codePoints().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t');
    }

}
