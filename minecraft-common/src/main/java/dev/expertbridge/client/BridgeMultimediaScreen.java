package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.api.UiPresentation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class BridgeMultimediaScreen extends Screen {
    static final UiPresentation.Theme SETTINGS_THEME = new UiPresentation.Theme(
            0xff101522, 0xff182437, 0xff25334b, 0xff47658a, 0xfff2f6ff, 0xffb4c4d9,
            0xff79dfff, 0xffc9b5ff, 0xffd1b8ff, 0xffffa8aa, 0xff82e6c7);
    static final UiPresentation SETTINGS_STYLE = new UiPresentation(SETTINGS_THEME, true, false, 0, 0);

    private final Screen parent;
    private Button share;
    private Button shareQuality;
    private Button rawMicrophone;
    private Button status;
    private boolean sideBySide;
    private boolean expanded;
    private Button expand;
    private Button overlay;
    private ClientVideoViews.Key pinned;
    private int controlsLeft;
    private int controlsWidth;

    BridgeMultimediaScreen(Screen parent) {
        super(ClientBridge.text("media"));
        this.parent = parent;
    }

    private Button toggle(int y, String label, java.util.function.BooleanSupplier value,
                        java.util.function.Consumer<Boolean> action) {
        return addRenderableWidget(Button.builder(state(label, value.getAsBoolean()), button -> {
            action.accept(!value.getAsBoolean());
            button.setMessage(state(label, value.getAsBoolean()));
        }).bounds(controlsLeft, y, controlsWidth, 20).build());
    }

    private static Component state(String label, boolean on) {
        return ClientBridge.text(label, ClientBridge.text(on ? "media_on" : "media_off"));
    }

    @Override protected void init() {
        ClientMultimediaVideo.VIEWS.screen(true);
        int buttonWidth = Math.min(100, (width - 20) / 3);
        int left = (width - buttonWidth * 3 - 10) / 2;
        expand = addRenderableWidget(Button.builder(ClientBridge.text(expanded ? "media_show_controls" : "media_expand_video"), button -> {
            expanded = !expanded;
            rebuildWidgets();
        }).bounds(left, height - 27, buttonWidth, 20).build());
        overlay = addRenderableWidget(Button.builder(overlayLabel(), button -> {
            var tiles = ClientMultimediaVideo.VIEWS.tiles();
            var wanted = tiles.stream().filter(tile -> tile.key().equals(pinned)).findFirst()
                    .orElse(tiles.isEmpty() ? null : tiles.getFirst());
            ClientMultimediaVideo.VIEWS.toggleOverlay(wanted == null ? null : wanted.key());
            if (ClientMultimediaVideo.VIEWS.hasOverlay()) minecraft.setScreen(null);
            else button.setMessage(overlayLabel());
        }).bounds(left + buttonWidth + 5, height - 27, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(left + buttonWidth * 2 + 10, height - 27, buttonWidth, 20).build());
        if (expanded) return;
        int statusWidth = Math.min(264, width - 16);
        status = addRenderableWidget(Button.builder(Component.empty(), button ->
                minecraft.setScreen(new BridgeMediaDiagnosticsScreen(this)))
                .bounds((width - statusWidth) / 2, 20, statusWidth, 14).build());
        status.setTooltip(Tooltip.create(ClientBridge.text("media_diag_open")));
        sideBySide = width >= 406;
        controlsWidth = sideBySide ? Math.min(254, width / 2 - 24) : Math.min(254, width - 16);
        controlsLeft = sideBySide ? 12 : (width - controlsWidth) / 2;
        toggle(48, "media_mic", ClientMultimedia::microphone, ClientMultimedia::microphone);
        toggle(72, "media_output", ClientMultimedia::listen, ClientMultimedia::listen);
        rawMicrophone = toggle(96, "media_raw", ClientMultimedia::share, ClientMultimedia::share);
        rawMicrophone.setTooltip(Tooltip.create(ClientBridge.text("media_raw_hint")));
        share = addRenderableWidget(Button.builder(shareLabel(), button -> {
            if (ClientMultimediaVideo.sharing()) ClientMultimediaVideo.stopSharing();
            else minecraft.setScreen(new BridgeVideoSourceScreen(this, ClientMultimedia.video()));
            button.setMessage(shareLabel());
        }).bounds(controlsLeft, 120, controlsWidth, 20).build());
        int half = (controlsWidth - 4) / 2;
        shareQuality = addRenderableWidget(Button.builder(Component.empty(), button -> {
            ClientMultimediaVideo.cycleQuality();
            tick();
        }).bounds(controlsLeft + half + 4, 120, controlsWidth - half - 4, 20).build());
        shareQuality.setTooltip(Tooltip.create(ClientBridge.text("media_capture_quality_hint")));
        addRenderableWidget(Button.builder(preference(), button -> {
            ClientMultimedia.cyclePreference();
            button.setMessage(preference());
        }).bounds(controlsLeft, 144, controlsWidth, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("media_voice_devices_short"), button ->
                minecraft.setScreen(new BridgeVoiceDeviceScreen(this)))
                .bounds(controlsLeft, 168, half, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("media_voice_levels"), button ->
                minecraft.setScreen(new BridgeVoiceLevelsScreen(this)))
                .bounds(controlsLeft + half + 4, 168, controlsWidth - half - 4, 20).build());
        tick();
    }

    private static Component shareLabel() {
        return ClientBridge.text(ClientMultimediaVideo.sharing() ? "media_capture_stop_short" : "media_capture_choose");
    }

    private static Component overlayLabel() {
        return ClientBridge.text(ClientMultimediaVideo.VIEWS.hasOverlay() ? "media_overlay_stop" : "media_overlay_start");
    }

    private static Component preference() {
        return ClientBridge.text("media_preferred", provider(ClientMultimedia.preferred(), "media_auto"));
    }

    static Component provider(Provider value, String fallback) {
        return value == null ? ClientBridge.text(fallback) : Component.literal(switch (value) {
            case NATIVE -> "ExpertBridge";
            case SIMPLE_VOICE_CHAT -> "Simple Voice Chat";
            case PLASMO_VOICE -> "Plasmo Voice";
        });
    }

    @Override public void tick() {
        expand.active = expanded || ClientMultimedia.connected(Medium.VIDEO);
        overlay.active = ClientMultimediaVideo.VIEWS.hasOverlay() || ClientMultimediaVideo.VIEWS.hasFrames();
        overlay.setMessage(overlayLabel());
        if (expanded) return;
        var connectionStatus = ClientBridge.text("media_status",
                provider(ClientMultimedia.activeProvider(), "media_idle"),
                ClientBridge.text(ClientMultimedia.connected(Medium.VIDEO) ? "media_connected" : "media_idle"));
        status.setMessage(font.width(connectionStatus) <= status.getWidth() - 12
                ? connectionStatus : ClientBridge.text("media_diagnostics"));
        rawMicrophone.active = ClientMultimedia.shareAvailable();
        rawMicrophone.setMessage(state("media_raw", ClientMultimedia.share()));
        share.active = ClientMultimediaVideo.sharing() || ClientMultimediaVideo.canShare(ClientMultimedia.video());
        share.setMessage(shareLabel());
        var quality = ClientMultimediaVideo.sharingQuality();
        share.setWidth(quality == null ? controlsWidth : (controlsWidth - 4) / 2);
        shareQuality.visible = shareQuality.active = quality != null;
        if (quality != null) {
            var actual = quality.effective();
            shareQuality.setMessage(actual == quality.requested()
                    ? ClientBridge.text("media_capture_live_quality", actual.settings().height(), actual.settings().fps())
                    : ClientBridge.text("media_capture_live_quality_reduced",
                            quality.requested().settings().height(), actual.settings().height()));
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xffffffff);
        if (expanded) {
            drawVideo(graphics, videoCells(), mouseX, mouseY);
            return;
        }
        Component activation = ClientMultimedia.inputSettings().activation()
                ? ClientBridge.text("media_mic_activated")
                : BridgeKeyControls.talkMapping().isUnbound() ? ClientBridge.text("media_ptt_unbound")
                : ClientBridge.text("media_ptt", BridgeKeyControls.talkMapping().getTranslatedKeyMessage());
        graphics.drawCenteredString(font, activation, width / 2, 37, 0xffcccccc);
        var preferred = ClientMultimedia.preferred();
        if (ClientMultimediaVideo.captureFailed())
            graphics.drawCenteredString(font, ClientBridge.text("media_capture_failed"), width / 2, 191, 0xffffaaaa);
        else if (ClientMultimedia.error() != null)
            graphics.drawCenteredString(font, ClientBridge.text("media_audio_error", ClientMultimedia.error()), width / 2, 191, 0xffffaaaa);
        else if (preferred != null && !ClientMultimedia.providerAvailable(preferred))
            graphics.drawCenteredString(font, ClientBridge.text("media_provider_unavailable", provider(preferred, "media_idle")), width / 2, 191, 0xffffaaaa);
        drawVideo(graphics, videoCells(), mouseX, mouseY);
    }

    private record Cell(ClientVideoViews.Tile tile, int x, int y, int width, int height) {
        boolean hit(double px, double py) { return px >= x && px < x + width && py >= y && py < y + height; }
    }

    private List<Cell> videoCells() {
        var tiles = ClientMultimediaVideo.VIEWS.tiles();
        if (tiles.isEmpty()) return List.of();
        int left = !expanded && sideBySide ? controlsLeft + controlsWidth + 12 : 8;
        int top = expanded ? 29 : sideBySide ? 48 : 206;
        int regionWidth = width - left - 8;
        int regionHeight = height - top - 33;
        if (regionWidth < 18 || regionHeight < 18) return List.of();
        if (pinned != null) {
            for (var tile : tiles) if (pinned.equals(tile.key())) return List.of(new Cell(tile, left, top, regionWidth, regionHeight));
            pinned = null;
        }
        int columns = Math.min(tiles.size(), 2);
        int rows = (tiles.size() + columns - 1) / columns;
        int cellWidth = (regionWidth - 4 * (columns - 1)) / columns;
        int cellHeight = (regionHeight - 4 * (rows - 1)) / rows;
        var cells = new ArrayList<Cell>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) cells.add(new Cell(tiles.get(i),
                left + (i % columns) * (cellWidth + 4), top + (i / columns) * (cellHeight + 4), cellWidth, cellHeight));
        return cells;
    }

    private void drawVideo(GuiGraphics graphics, List<Cell> cells, int mouseX, int mouseY) {
        for (var cell : cells) {
            var tile = cell.tile();
            graphics.fill(cell.x(), cell.y(), cell.x() + cell.width(), cell.y() + cell.height(), 0xaa101827);
            ClientVideoViews.draw(graphics, tile, cell.x(), cell.y(), cell.width(), cell.height());
            if (cell.hit(mouseX, mouseY)) {
                var name = minecraft.getConnection() == null ? null : minecraft.getConnection().getPlayerInfo(tile.key().source());
                if (name != null) graphics.drawString(font, name.getProfile().name(), cell.x() + 4, cell.y() + 4, 0xffffffff);
            }
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (super.mouseClicked(event, twice)) return true;
        if (event.button() == 0) for (var cell : videoCells()) {
            if (!cell.hit(event.x(), event.y())) continue;
            pinned = cell.tile().key().equals(pinned) ? null : cell.tile().key();
            return true;
        }
        return false;
    }

    boolean watchingVideo() { return expanded; }

    @Override public void removed() { ClientMultimediaVideo.VIEWS.screen(false); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
