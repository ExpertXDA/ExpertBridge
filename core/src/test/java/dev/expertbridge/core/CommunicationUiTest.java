package dev.expertbridge.core;

import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class CommunicationUiTest {
    private static UiDocument window(String name) {
        return new UiDocument(new ActionId("demo:" + name), 33,
                UiNodes.node("root", UiDocument.Kind.PANEL).text(name).build());
    }

    @Test void returningToAParentRechecksAccessAndUsesAFreshDocument() {
        UUID viewer = UUID.randomUUID();
        var ui = new ServerUis(id -> true, (id, data) -> {}, () -> 1000, error -> fail(error));
        ui.negotiate(viewer, 7);
        var owner = ui.register("demo");
        var session = owner.open(viewer, window("parent"));
        ui.receive(viewer, new Wire.UiReady(7, session, 1));
        var authorized = new AtomicBoolean(false);
        var freshParent = new UiDocument(new ActionId("demo:parent"), 33,
                UiNodes.node("root", UiDocument.Kind.PANEL).text("fresh parent").build());
        assertTrue(owner.navigate(viewer, session, 1, window("child"),
                () -> authorized.get() ? Optional.of(freshParent) : Optional.empty()));
        ui.receive(viewer, new Wire.UiReady(7, session, 2));
        ui.receive(viewer, new Wire.UiAction(7, session, 2, 0, "@back", ""));
        assertEquals(window("child"), owner.document(viewer, session).orElseThrow());
        authorized.set(true);
        ui.receive(viewer, new Wire.UiAction(7, session, 2, 1, "@back", ""));
        ui.receive(viewer, new Wire.UiReady(7, session, 3));
        assertEquals(freshParent, owner.document(viewer, session).orElseThrow());
        var snapshot = new UiWire.Snapshot(session, 7, 2, window("child"), null, 1);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
    }

    @Test void measuredActionsUseTheExactRowRevisionAndOwner() {
        var menu = new ActionMenu(List.of(new ActionMenu.Item("share", "Share", true, new ActionId("demo:share")),
                new ActionMenu.Item("copy", "Copy", true, null)));
        var row = new MeasuredList.Row("row", 4, "Content", menu);
        var list = new MeasuredList(5, "previous", "", 20, 19, true, List.of(row));
        assertFalse(list.accepts(new MeasuredList.Choose(5, "row", 3, "share")));
        assertFalse(list.accepts(new MeasuredList.Choose(5, "row", 4, "copy")));
        assertFalse(list.accepts(new MeasuredList.Page(5, true, "different", 20)));
        assertTrue(list.accepts(new MeasuredList.Visible(5, "row", "row", 2, true)));
        var chosen = new MeasuredList.Choose(5, "row", 4, "share");
        assertEquals(new ActionId("demo:share"), list.menuAction(chosen).orElseThrow());
        assertEquals(chosen, MeasuredList.Request.parse(chosen.value()));
        var root = UiNodes.node("measure", UiDocument.Kind.MEASURED_LIST).size(160, 80)
                .action(new ActionId("demo:page")).measuredList(list).build();
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(new ActionId("demo:list"), 32, root));
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 7, 1,
                new UiDocument(new ActionId("demo:list"), 33, root));
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
    }

    @Test void onlyNegotiatedCurrentReceiptsCanTriggerAToastAction() {
        UUID viewer = UUID.randomUUID();
        var packets = new ArrayList<ClientNoticeWire.Message>();
        var clock = new AtomicLong();
        var notices = new ServerClientNotices(id -> true, (id, data) -> packets.add(ClientNoticeWire.decode(
                ((Wire.ClientNoticeData) Wire.decode(data)).payload())), clock::get);
        var owner = notices.register("demo");
        var action = new ActionId("demo:confirm");
        var toast = new ClientNotices.Toast("test", "Title", "Body", ClientNotices.Signal.INFO, 1000,
                List.of(new ClientNotices.ToastAction(action, "Confirm")));
        notices.negotiate(viewer, 7, 1);
        assertFalse(owner.toast(viewer, toast));
        notices.negotiateEntries(viewer, 7, true);
        assertTrue(owner.toast(viewer, toast));
        var first = assertInstanceOf(ClientNoticeWire.ToastFrame.class, packets.getLast());
        var events = new ArrayList<ClientNotices.ToastRequest>();
        owner.onToastAction(events::add);
        assertTrue(owner.toast(viewer, toast));
        var second = assertInstanceOf(ClientNoticeWire.ToastFrame.class, packets.getLast());
        notices.gesture(viewer, new ClientNoticeWire.ToastGesture(7, first.sequence(), "demo", "test", action));
        assertTrue(events.isEmpty());
        var request = new ClientNoticeWire.ToastGesture(7, second.sequence(), "demo", "test", action);
        notices.gesture(viewer, request);
        notices.gesture(viewer, request);
        assertEquals(List.of(new ClientNotices.ToastRequest(viewer, "test", action)), events);
        assertInstanceOf(ClientNoticeWire.ToastDismiss.class, packets.getLast());
    }

    @Test void mediaPreviewRefreshDoesNotRejectTheNextToolbarClick() {
        UUID player = UUID.randomUUID();
        var ui = new ServerUis(id -> true, (id, data) -> {}, () -> 1000, error -> fail(error));
        ui.negotiate(player, 7, 37);
        var owner = ui.register("demo");
        var actions = new ArrayList<Uis.Action>();
        owner.onAction(actions::add);
        var session = owner.chatComposer(player, toolbar(java.util.Map.of(), true));
        ui.receive(player, new Wire.UiReady(7, session, 1));
        ui.receive(player, new Wire.UiAction(7, session, 1, 0, "bar", "OPEN"));

        var image = new MediaView(URI.create("https://example.test"), new MediaView.Ref("photo",
                MediaView.Format.PNG, "0".repeat(64), 12, 12, 128, 100000, "/images/photo",
                "lease-token-for-tests"), "Photo", false);
        var previews = java.util.Map.of("photo", image);
        assertTrue(owner.updateLive(player, session, toolbar(previews, true)));
        ui.receive(player, new Wire.UiAction(7, session, 1, 1, "voice", ""));
        assertEquals(List.of("bar", "voice"), actions.stream().map(Uis.Action::key).toList());

        assertTrue(owner.updateLive(player, session, toolbar(previews, false)));
        ui.receive(player, new Wire.UiAction(7, session, 1, 2, "voice", ""));
        assertEquals(2, actions.size());
    }

    private static UiDocument toolbar(java.util.Map<String, MediaView> previews, boolean voiceEnabled) {
        var voice = UiNodes.node("voice", UiDocument.Kind.BUTTON).text("Voice note")
                .action(new ActionId("demo:voice")).enabled(voiceEnabled).build();
        var root = UiNodes.node("bar", UiDocument.Kind.CHAT_TOOLBAR).action(new ActionId("demo:lifecycle"))
                .tooltip(ChatSurface.SPLIT_TOOLBAR).chatToolbar(new ChatSurface(ChatSurface.Anchor.LEFT, "", previews))
                .add(voice).build();
        return new UiDocument(new ActionId("demo:toolbar"), 37, root, UiDocument.Surface.CHAT_COMPOSER);
    }

    @Test void rejectsMediaOriginsAndKeepsBearerOutOfDiagnostics() {
        String bearer = "lease-token-for-tests";
        var ref = new MediaView.Ref("image", MediaView.Format.PNG, "0".repeat(64), 1, 1, 80, 100000,
                "/images/one", bearer);
        assertFalse(ref.toString().contains(bearer));
        assertThrows(IllegalArgumentException.class, () -> new MediaView(URI.create("http://example.test"), ref, "Image", false));
        assertThrows(IllegalArgumentException.class, () -> new MediaView(URI.create("https://example.test/images"), ref, "Image", false));
        assertThrows(IllegalArgumentException.class, () -> new MediaView.Ref("image", MediaView.Format.PNG, "0".repeat(64),
                1, 1, 80, 100000, "//outside.test/image", bearer));
    }
}
