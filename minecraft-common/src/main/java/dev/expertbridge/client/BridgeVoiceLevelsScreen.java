package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Provider;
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
    private static final UiPresentation.Theme THEME = new UiPresentation.Theme(
            0xff101522, 0xff182437, 0xff25334b, 0xff47658a, 0xfff2f6ff, 0xffb4c4d9,
            0xff79dfff, 0xffc9b5ff, 0xffd1b8ff, 0xffffa8aa, 0xff82e6c7);
    private static final UiPresentation STYLE = new UiPresentation(THEME, true, false, 0, 0);
    private final Screen parent;
    private List<Row> rows;
    private int page;
    private int left;
    private int rowWidth;
    private int slots;
    private int top;
    private int panelHeight;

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
        rowWidth = Math.min(228, width - 18);
        left = (width - rowWidth) / 2;
        slots = Math.clamp((height - 94) / 20, 1, 8);
        page = Math.clamp(page, 0, Math.max(0, (rows.size() - 1) / slots));
        var displayed = rows.subList(Math.min(page * slots, rows.size()), Math.min((page + 1) * slots, rows.size()));
        panelHeight = 75 + Math.max(1, displayed.size()) * 20;
        top = Math.max(7, (height - panelHeight) / 2);
        for (int i = 0; i < displayed.size(); i++) {
            var row = displayed.get(i);
            var slider = new VoiceParticipantSlider(left + rowWidth - 93, top + 24 + i * 20, 86, 18,
                    row.name(), row.speaker(), THEME);
            slider.ready(true);
            addRenderableWidget(slider);
        }
        int y = top + panelHeight - 47;
        boolean pages = rows.size() > slots;
        if (pages) {
            var back = button(Component.literal("<"), left + 6, y, 20, b -> { page--; rebuildWidgets(); });
            back.active = page > 0;
            var next = button(Component.literal(">"), left + rowWidth - 26, y, 20, b -> { page++; rebuildWidgets(); });
            next.active = (page + 1) * slots < rows.size();
        }
        int refreshInset = pages ? 28 : 18;
        button(ClientBridge.text("media_voice_levels_refresh"), left + refreshInset, y, rowWidth - 2 * refreshInset, b -> {
            rows = rows(false);
            page = 0;
            rebuildWidgets();
        });
        int half = (rowWidth - 18) / 2;
        button(hudLabel(), left + 6, y + 22, half, b -> {
            ClientUiPreferences.set(HUD, Boolean.toString(!hudEnabled()));
            b.setMessage(hudLabel());
        });
        button(ClientBridge.text("close"), left + half + 12, y + 22, half, b -> onClose());
    }

    private Button button(Component text, int x, int y, int width, Button.OnPress press) {
        var control = new BridgeButton(x, y, width, 18, text, THEME.interactive(), press);
        control.flat(true);
        control.presentation(STYLE, false, false);
        return addRenderableWidget(control);
    }

    private static boolean hudEnabled() { return Boolean.parseBoolean(ClientUiPreferences.get(HUD, "false")); }

    private static Component hudLabel() {
        return ClientBridge.text("media_voice_hud", ClientBridge.text(hudEnabled() ? "media_on" : "media_off"));
    }

    static void renderHud(GuiGraphics graphics) {
        if (ClientMultimedia.activeProvider() != Provider.NATIVE || !hudEnabled()) return;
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
        graphics.fill(0, 0, width, height, 0x66070e16);
        graphics.fill(left, top, left + rowWidth, top + panelHeight, THEME.background());
        graphics.fill(left, top, left + rowWidth, top + 20, THEME.panel());
        graphics.fill(left, top + 20, left + rowWidth, top + 21, THEME.border());
        graphics.drawString(font, title, left + 8, top + 7, THEME.text(), false);
        if (rows.isEmpty()) graphics.drawString(font, ClientBridge.text("media_voice_levels_empty"),
                left + 8, top + 30, THEME.muted(), false);
        for (int index = page * slots; index < Math.min((page + 1) * slots, rows.size()); index++) {
            String name = font.plainSubstrByWidth(rows.get(index).name(), rowWidth - 105);
            graphics.drawString(font, name, left + 8, top + 29 + (index - page * slots) * 20, THEME.text(), false);
        }
        super.render(graphics, mouseX, mouseY, delta);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { ClientVoiceMix.save(); }
}
