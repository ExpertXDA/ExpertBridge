package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.AttachmentInput;
import dev.expertbridge.api.MediaView;
import dev.expertbridge.api.MeasuredList;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiNodes;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UiFileAttachmentTest {
    @Test
    void stagedPreviewsDoNotShrinkTheUploadBelowItsMinimum() {
        var action = new ActionId("example:attach");
        var slot = new AttachmentInput(URI.create("https://example.test"), "/upload", "fixture-attachment-bearer", 1,
                Set.of(MediaView.Format.PNG), 512);
        var draft = UiNodes.node("composer", UiDocument.Kind.COLUMN).size(280, 140)
                .add(UiNodes.node("staged", UiDocument.Kind.PANEL).size(280, 70).build(),
                        UiNodes.node("attach", UiDocument.Kind.ATTACHMENT_INPUT).size(280, 44)
                                .action(action).attachment(slot).build()).build();
        var root = UiNodes.node("root", UiDocument.Kind.COLUMN).size(280, 176).tooltip(UiDocument.VIEWPORT_WINDOW)
                .add(UiNodes.node("header", UiDocument.Kind.TEXT).size(280, 30).build(), draft).build();
        var compact = UiResponsiveLayout.window(root, 180, 140, (text, width) -> 10);
        var upload = compact.children().getLast().children().getLast();
        assertEquals(44.0, upload.bounds().height());
        assertEquals(slot, upload.control());
    }

    @Test
    void negotiatedFilesRoundTripInBothAnUploadSlotAndAMeasuredRow() {
        var action = new ActionId("example:file");
        var origin = URI.create("https://example.test");
        var slot = new AttachmentInput(origin, "/upload", "fixture-attachment-bearer", 1, Set.of(MediaView.Format.FILE), 512);
        var download = new MediaView(origin, new MediaView.Ref("file-1", MediaView.Format.FILE, "a".repeat(64), 0, 0,
                7, 1, "/download", "fixture-attachment-bearer"), "Карта.txt", false);
        var list = new MeasuredList(1, "", "", 6, 24, true,
                List.of(new MeasuredList.Row("row-1", 1, "Attachment", new dev.expertbridge.api.ActionMenu(List.of()), download)));
        var root = UiNodes.node("root", UiDocument.Kind.PANEL).size(192, 100)
                .add(UiNodes.node("upload", UiDocument.Kind.ATTACHMENT_INPUT).size(160, 44).action(action).attachment(slot).build(),
                        UiNodes.node("history", UiDocument.Kind.MEASURED_LIST).at(0, 45).size(160, 55).action(action).measuredList(list).build())
                .build();
        var document = new UiDocument(action, MediaView.FILE_SCHEMA, root);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, document);
        UiSupport.validate(document);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertEquals(MediaView.FILE_SCHEMA, document.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(action, 43, root));
    }
}
