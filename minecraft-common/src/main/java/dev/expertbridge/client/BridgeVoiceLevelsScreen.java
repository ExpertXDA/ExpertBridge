package dev.expertbridge.client;

import dev.expertbridge.api.UiPresentation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Receiver-local voice levels for players heard in any authorized Bridge channel. */
final class BridgeVoiceLevelsScreen extends Screen {
    private static final String HUD = "media.voice-activity-hud";
    private final Screen parent;
    private List<Row> rows;
    private int page;
    private int left;
    private int rowWidth;
    private int slots;

    private record Row(ClientVoiceMix.Speaker speaker, String name) { }

    BridgeVoiceLevelsScreen(Screen parent) {
        super(ClientBridge.text("media_voice_levels"));
        this.parent = parent;
    }

    private static List<Row> rows(boolean activeOnly) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return List.of();
        var rows = new ArrayList<Row>();
        var players = new HashSet<UUID>();
        for (var speaker : ClientVoiceMix.speakers(activeOnly)) {
            var profile = connection.getPlayerInfo(speaker.player());
            if (profile != null && ClientMultimedia.receivesVoice(speaker.channel()) && players.add(speaker.player()))
                rows.add(new Row(speaker, profile.getProfile().name()));
        }
        return List.copyOf(rows);
    }

    @Override protected void init() {
        ClientVoiceMix.load();
        if (rows == null) rows = rows(false);
        rowWidth = Math.min(290, width - 18);
        left = (width - rowWidth) / 2;
        slots = Math.clamp((height - 93) / 21, 1, 8);
        page = Math.clamp(page, 0, Math.max(0, (rows.size() - 1) / slots));
        var displayed = rows.subList(Math.min(page * slots, rows.size()), Math.min((page + 1) * slots, rows.size()));
        for (int i = 0; i < displayed.size(); i++) {
            var row = displayed.get(i);
            var slider = new VoiceParticipantSlider(left + rowWidth - 86, 33 + i * 21, 86, 18,
                    row.name(), row.speaker(), UiPresentation.DEFAULT);
            slider.ready(true);
            addRenderableWidget(slider);
        }
        int y = height - 52;
        var back = addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; rebuildWidgets(); })
                .bounds(left, y, 20, 20).build());
        back.active = page > 0;
        var next = addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; rebuildWidgets(); })
                .bounds(left + rowWidth - 20, y, 20, 20).build());
        next.active = (page + 1) * slots < rows.size();
        addRenderableWidget(Button.builder(ClientBridge.text("media_voice_levels_refresh"), b -> {
            rows = rows(false);
            page = 0;
            rebuildWidgets();
        }).bounds(left + 24, y, rowWidth - 48, 20).build());
        int footer = height - 28;
        int half = (rowWidth - 4) / 2;
        addRenderableWidget(Button.builder(hudLabel(), b -> {
            ClientUiPreferences.set(HUD, Boolean.toString(!hudEnabled()));
            b.setMessage(hudLabel());
        }).bounds(left, footer, half, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), b -> onClose())
                .bounds(left + half + 4, footer, rowWidth - half - 4, 20).build());
    }

    private static boolean hudEnabled() { return Boolean.parseBoolean(ClientUiPreferences.get(HUD, "false")); }

    private static Component hudLabel() {
        return ClientBridge.text("media_voice_hud", ClientBridge.text(hudEnabled() ? "media_on" : "media_off"));
    }

    static void renderHud(GuiGraphics graphics) {
        if (ClientMultimedia.activeProvider() != dev.expertbridge.api.Multimedia.Provider.NATIVE || !hudEnabled()) return;
        var font = Minecraft.getInstance().font;
        int row = 0;
        for (var voice : rows(true)) {
            String name = font.plainSubstrByWidth(voice.name(), Math.min(100, graphics.guiWidth() / 4));
            int y = 28 + row * 12;
            graphics.fill(6, y - 2, 17 + font.width(name), y + 9, 0xd0182437);
            graphics.fill(8, y + 1, 10, y + 6, 0xff82e6c7);
            graphics.drawString(font, name, 13, y, 0xfff2f6ff, false);
            if (++row == 3) break;
        }
    }

    @Override public void tick() {
        for (var child : children()) if (child instanceof VoiceParticipantSlider slider) slider.ready(true);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 12, 0xfff2f6ff);
        if (rows.isEmpty()) graphics.drawCenteredString(font, ClientBridge.text("media_voice_levels_empty"),
                width / 2, 42, 0xffb4c4d9);
        for (int index = page * slots; index < Math.min((page + 1) * slots, rows.size()); index++) {
            String name = font.plainSubstrByWidth(rows.get(index).name(), rowWidth - 99);
            graphics.drawString(font, name, left + 4, 39 + (index - page * slots) * 21, 0xfff2f6ff, false);
        }
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { ClientVoiceMix.save(); }
}
