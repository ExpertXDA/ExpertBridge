package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

final class ChatUiExample implements AutoCloseable {
    private static final String PERMISSION = "expertbridge.ui-example";
    private final Uis service;
    private final Uis.Owner owner;

    ChatUiExample(Uis service) {
        this.service = service;
        owner = service.register("chatdemo");
        owner.onDraftSubmit(request -> {
            var player = Bukkit.getPlayer(request.player());
            if (player == null || !player.hasPermission(PERMISSION) || !request.scope().equals("self"))
                return Uis.DraftReply.rejected("You no longer have access to this editor.");
            player.sendMessage(request.text());
            return Uis.DraftReply.accepted(UUID.randomUUID().toString());
        });
        owner.onAction(request -> {
            var player = Bukkit.getPlayer(request.player());
            if (player == null || !player.hasPermission(PERMISSION)) return;
            if (request.key().equals("channel")) owner.update(player.getUniqueId(), request.session(), composer(false));
            else if (request.key().equals("open")) open(player, "bridgefeed");
            else if (request.action().equals(new ActionId("chatdemo:inspect"))
                    && MeasuredList.Request.parse(request.value()) instanceof MeasuredList.Choose choice
                    && choice.row().equals("inventory")) {
                UUID id = player.getUniqueId();
                owner.navigate(id, request.session(), request.revision(), itemSnapshot(),
                        () -> player.isOnline() && player.hasPermission(PERMISSION)
                                ? java.util.Optional.of(feed()) : java.util.Optional.empty());
            }
        });
    }

    void open(Player player, String command) {
        boolean toolbar = command.equals("bridgecomposer");
        var document = switch (command) {
            case "bridgecomposer" -> composer(true);
            case "bridgefeed" -> feed();
            default -> draft();
        };
        UUID id = player.getUniqueId();
        if (service.capabilities(id).filter(c -> c.supports(document)).isEmpty()) {
            player.sendMessage("This example requires a Bridge client with UI schema 33.");
            return;
        }
        try {
            if (toolbar) owner.chatComposer(id, document);
            else owner.open(id, document);
        } catch (IllegalStateException unavailable) {
            player.sendMessage("A Bridge window or chat toolbar is already active.");
        }
    }

    private static UiDocument draft() {
        var editor = UiNodes.node("draft", UiDocument.Kind.LOCAL_DRAFT)
                .at(8, 24).size(226, 82).text("Write to yourself. Ctrl+Enter sends.")
                .action(new ActionId("chatdemo:send"))
                .draft(new UiDraft("self", 1024, 512, false, "", List.of())).build();
        return new UiDocument(new ActionId("chatdemo:draft"), 33,
                UiNodes.node("root", UiDocument.Kind.PANEL).size(242, 116).text("Local draft")
                        .add(editor).build());
    }

    private static UiDocument composer(boolean local) {
        var button = UiNodes.node("channel", UiDocument.Kind.BUTTON).text(local ? "Local" : "Selected")
                .action(new ActionId("chatdemo:channel")).build();
        var open = UiNodes.node("open", UiDocument.Kind.BUTTON).text("History")
                .action(new ActionId("chatdemo:open")).build();
        var root = UiNodes.node("bar", UiDocument.Kind.CHAT_TOOLBAR).action(new ActionId("chatdemo:lifecycle"))
                .chatToolbar(new ChatSurface(ChatSurface.Anchor.LEFT, "open")).add(button, open).build();
        return new UiDocument(new ActionId("chatdemo:composer"), 33, root, UiDocument.Surface.CHAT_COMPOSER);
    }

    private static UiDocument feed() {
        var menu = new ActionMenu(List.of(new ActionMenu.Item("inspect", "Inspect snapshot", true,
                new ActionId("chatdemo:inspect")), new ActionMenu.Item("copy", "Copy text", true, null)));
        var lines = List.of(new MeasuredList.Row("welcome", 1,
                        "Rows adapt to the window width. Long text wraps while nearby entries retain their position.",
                        new ActionMenu(List.of())),
                new MeasuredList.Row("inventory", 1, "Open the row menu to inspect a read-only item snapshot.", menu));
        var list = UiNodes.node("history", UiDocument.Kind.MEASURED_LIST).at(8, 24).size(230, 93).text("Example history")
                .action(new ActionId("chatdemo:history")).measuredList(new MeasuredList(1, "", "", 20, 20, true, lines)).build();
        return new UiDocument(new ActionId("chatdemo:feed"), 33,
                UiNodes.node("root", UiDocument.Kind.PANEL).size(246, 128).text("Example history").add(list).build());
    }

    private static UiDocument itemSnapshot() {
        var grid = UiNodes.node("items", UiDocument.Kind.ITEM_GRID).at(8, 24).size(72, 22)
                .itemGrid(new UiItemGrid(4, List.of("{\"id\":\"minecraft:apple\",\"count\":3}",
                        "{\"id\":\"minecraft:map\",\"count\":1}", "", "{\"id\":\"minecraft:book\",\"count\":1}"))).build();
        return new UiDocument(new ActionId("chatdemo:snapshot"), 33,
                UiNodes.node("root", UiDocument.Kind.PANEL).size(160, 58).text("Item snapshot").add(grid).build());
    }

    @Override public void close() { owner.close(); }
}
