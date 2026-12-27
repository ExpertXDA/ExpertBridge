package dev.expertbridge.client;

import dev.expertbridge.api.WorkbenchActions;
import dev.expertbridge.api.WorkbenchActions.Choice;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.recipebook.CraftingRecipeBookComponent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.List;

/** Optional server actions inside the native panel, with no command or local screen transition. */
public final class FabricWorkbenchButton {
    private static final int PANEL_WIDTH = 176;
    private static final int PANEL_HEIGHT = 166;
    private static FabricWorkbenchButton current;

    private record Frame(byte[] bytes) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(Identifier.parse(WorkbenchActions.CHANNEL));
        static final StreamCodec<FriendlyByteBuf, Frame> CODEC = StreamCodec.of(
                (out, frame) -> out.writeBytes(frame.bytes()), in -> {
                    int length = in.readableBytes();
                    if (length > WorkbenchActions.MAX_BYTES) {
                        in.skipBytes(length);
                        return new Frame(new byte[0]);
                    }
                    var bytes = new byte[length];
                    in.readBytes(bytes);
                    return new Frame(bytes);
                });

        @Override public Type<Frame> type() { return TYPE; }
    }

    private final Minecraft client;
    private final CraftingScreen table;
    private final CraftingRecipeBookComponent book;
    private final Button[] actions = new Button[2];
    private final Button previous, next;
    private WorkbenchActions.Menu menu;
    private List<Choice> displayed = List.of();
    private int page;

    public static void initialize() {
        PayloadTypeRegistry.playC2S().register(Frame.TYPE, Frame.CODEC);
        PayloadTypeRegistry.playS2C().register(Frame.TYPE, Frame.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Frame.TYPE, (frame, context) -> context.client().execute(() -> {
            var view = current;
            if (view == null || view.menu == null || !view.supported()) return;
            try {
                if (WorkbenchActions.decode(frame.bytes()) instanceof WorkbenchActions.Offer offer)
                    view.menu.accept(offer);
            } catch (IllegalArgumentException ignored) {
                // Invalid optional offers do not affect vanilla crafting.
            }
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> reset());
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof CraftingScreen table)) return;
            var book = table.children().stream().filter(CraftingRecipeBookComponent.class::isInstance)
                    .map(CraftingRecipeBookComponent.class::cast).findFirst().orElse(null);
            if (book != null) new FabricWorkbenchButton(client, table, book);
        });
    }

    private FabricWorkbenchButton(Minecraft client, CraftingScreen table, CraftingRecipeBookComponent book) {
        this.client = client;
        this.table = table;
        this.book = book;
        actions[0] = add("", 56, b -> click(0));
        actions[1] = add("", 56, b -> click(1));
        previous = add("‹", 13, b -> show(page - 1));
        next = add("›", 13, b -> show(page + 1));
        ScreenEvents.beforeRender(table).register((screen, graphics, x, y, delta) -> update());
        ScreenEvents.remove(table).register(screen -> {
            if (current == this) reset();
        });
    }

    private Button add(String title, int width, Button.OnPress press) {
        var button = Button.builder(Component.literal(title), press).size(width, 16).build();
        button.visible = false;
        Screens.getButtons(table).add(button);
        return button;
    }

    private boolean supported() {
        return client.screen == table && client.player != null && client.player.containerMenu == table.getMenu()
                && ClientBridge.active() && ClientBridge.uiEnabled() && ClientPlayNetworking.canSend(Frame.TYPE);
    }

    private static void reset() {
        if (current == null) return;
        current.menu = null;
        current.displayed = List.of();
        current.page = 0;
        current.hide();
        current = null;
    }

    private void hide() {
        actions[0].visible = actions[1].visible = previous.visible = next.visible = false;
    }

    private void update() {
        if (!supported()) {
            if (current == this) reset();
            return;
        }
        if (current != this) {
            reset();
            current = this;
            menu = new WorkbenchActions.Menu();
            ClientPlayNetworking.send(new Frame(WorkbenchActions.encode(menu.query())));
        }
        if (displayed != menu.choices()) {
            displayed = menu.choices();
            show(page);
        }
        // Follow vanilla's offset when the recipe book opens. On narrow screens the book covers the table.
        int left = book.updateScreenPosition(table.width, PANEL_WIDTH);
        int top = (table.height - PANEL_HEIGHT) / 2;
        if (displayed.isEmpty() || book.isVisible() && left == (table.width - PANEL_WIDTH) / 2) {
            hide();
            return;
        }
        for (int i = 0; i < actions.length; i++) {
            var button = actions[i];
            button.visible = page * 2 + i < displayed.size();
            button.setPosition(left + (i == 0 ? 104 : 101), top + (i == 0 ? 7 : 59));
            button.active = table.getMenu().getCarried().isEmpty();
        }
        previous.visible = next.visible = displayed.size() > 2;
        previous.setPosition(left + 86, top + 59);
        next.setPosition(left + 159, top + 59);
        previous.active = page > 0;
        next.active = (page + 1) * 2 < displayed.size();
    }

    private void show(int requested) {
        page = Math.clamp(requested, 0, Math.max(0, (displayed.size() - 1) / 2));
        for (int i = 0; i < actions.length && page * 2 + i < displayed.size(); i++) {
            var choice = displayed.get(page * 2 + i);
            var button = actions[i];
            String label = choice.label();
            if (client.font.width(label) > button.getWidth() - 6)
                label = client.font.plainSubstrByWidth(label, button.getWidth() - 6 - client.font.width("…")) + "…";
            button.setMessage(Component.literal(label));
            button.setTooltip(label.equals(choice.label()) ? null : Tooltip.create(Component.literal(choice.label())));
        }
    }

    private void click(int row) {
        int index = page * 2 + row;
        if (current != this || !supported() || !table.getMenu().getCarried().isEmpty()
                || displayed != menu.choices() || index >= displayed.size()) return;
        ClientPlayNetworking.send(new Frame(WorkbenchActions.encode(displayed.get(index).click())));
    }
}
