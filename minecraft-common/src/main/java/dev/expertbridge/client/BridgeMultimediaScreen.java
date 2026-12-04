package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

final class BridgeMultimediaScreen extends Screen {
    private final Screen parent;
    private Button share;
    private Button rawMicrophone;
    private boolean sideBySide;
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
        ClientMultimediaVideo.viewing(true);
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
        addRenderableWidget(Button.builder(preference(), button -> {
            ClientMultimedia.cyclePreference();
            button.setMessage(preference());
        }).bounds(controlsLeft, 144, controlsWidth, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("media_voice_devices"), button ->
                minecraft.setScreen(new BridgeVoiceDeviceScreen(this)))
                .bounds(controlsLeft, 168, controlsWidth, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(width / 2 - 65, height - 27, 130, 20).build());
        tick();
    }

    private static Component shareLabel() {
        return ClientBridge.text(ClientMultimediaVideo.sharing() ? "media_capture_stop" : "media_capture_choose");
    }

    private static Component preference() {
        return ClientBridge.text("media_preferred", provider(ClientMultimedia.preferred(), "media_auto"));
    }

    private static Component provider(Provider value, String fallback) {
        return value == null ? ClientBridge.text(fallback) : Component.literal(switch (value) {
            case NATIVE -> "ExpertBridge";
            case SIMPLE_VOICE_CHAT -> "Simple Voice Chat";
            case PLASMO_VOICE -> "Plasmo Voice";
        });
    }

    @Override public void tick() {
        rawMicrophone.active = ClientMultimedia.shareAvailable();
        rawMicrophone.setMessage(state("media_raw", ClientMultimedia.share()));
        share.active = ClientMultimediaVideo.sharing() || ClientMultimediaVideo.canShare(ClientMultimedia.video());
        share.setMessage(shareLabel());
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xffffffff);
        graphics.drawCenteredString(font, ClientBridge.text("media_status",
                provider(ClientMultimedia.activeProvider(), "media_idle"),
                ClientBridge.text(ClientMultimedia.connected(Medium.VIDEO) ? "media_connected" : "media_idle")),
                width / 2, 23, 0xffcccccc);
        Component activation = ClientMultimedia.inputSettings().activation()
                ? ClientBridge.text("media_mic_activated")
                : ClientBridge.text("media_ptt", BridgeKeyControls.talkMapping().getTranslatedKeyMessage());
        graphics.drawCenteredString(font, activation, width / 2, 35, 0xffcccccc);
        var preferred = ClientMultimedia.preferred();
        if (ClientMultimediaVideo.captureFailed())
            graphics.drawCenteredString(font, ClientBridge.text("media_capture_failed"), width / 2, 191, 0xffffaaaa);
        else if (ClientMultimedia.error() != null)
            graphics.drawCenteredString(font, ClientBridge.text("media_audio_error", ClientMultimedia.error()), width / 2, 191, 0xffffaaaa);
        else if (preferred != null && !ClientMultimedia.providerAvailable(preferred))
            graphics.drawCenteredString(font, ClientBridge.text("media_provider_unavailable", provider(preferred, "media_idle")), width / 2, 191, 0xffffaaaa);
        int w = ClientMultimediaVideo.videoWidth(), h = ClientMultimediaVideo.videoHeight();
        int viewLeft = sideBySide ? controlsLeft + controlsWidth + 12 : 8;
        int viewTop = sideBySide ? 48 : 206;
        int viewWidth = width - viewLeft - 8;
        int viewHeight = height - viewTop - 32;
        if (w == 0 || viewHeight < 12 || viewWidth < 12) return;
        double scale = Math.min(viewWidth / (double) w, viewHeight / (double) h);
        int drawnW = Math.max(1, (int) (w * scale)), drawnH = Math.max(1, (int) (h * scale));
        graphics.blit(RenderPipelines.GUI_TEXTURED, ClientMultimediaVideo.TEXTURE,
                viewLeft + (viewWidth - drawnW) / 2, viewTop,
                0, 0, drawnW, drawnH, w, h, w, h);
    }

    @Override public void removed() { ClientMultimediaVideo.viewing(false); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
