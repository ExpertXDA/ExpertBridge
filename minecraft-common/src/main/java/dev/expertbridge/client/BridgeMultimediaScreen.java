package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

final class BridgeMultimediaScreen extends Screen {
    private final Screen parent;
    private Button share;

    BridgeMultimediaScreen(Screen parent) {
        super(ClientBridge.text("media"));
        this.parent = parent;
    }

    private void toggle(int y, String label, java.util.function.BooleanSupplier value,
                        java.util.function.Consumer<Boolean> action) {
        addRenderableWidget(Button.builder(state(label, value.getAsBoolean()), button -> {
            action.accept(!value.getAsBoolean());
            button.setMessage(state(label, value.getAsBoolean()));
        }).bounds(width / 2 - 127, y, 254, 20).build());
    }

    private static Component state(String label, boolean on) {
        return ClientBridge.text(label, ClientBridge.text(on ? "media_on" : "media_off"));
    }

    @Override protected void init() {
        ClientMultimediaVideo.viewing(true);
        toggle(48, "media_mic", ClientMultimedia::microphone, ClientMultimedia::microphone);
        toggle(72, "media_output", ClientMultimedia::listen, ClientMultimedia::listen);
        toggle(96, "media_raw", ClientMultimedia::share, ClientMultimedia::share);
        share = addRenderableWidget(Button.builder(state("media_game", ClientMultimediaVideo.sharing()), button -> {
            if (ClientMultimediaVideo.sharing()) ClientMultimediaVideo.stopSharing();
            else {
                ClientMultimediaVideo.share(ClientMultimedia.video());
                if (ClientMultimediaVideo.sharing()) minecraft.setScreen(null);
            }
            button.setMessage(state("media_game", ClientMultimediaVideo.sharing()));
        }).bounds(width / 2 - 127, 120, 254, 20).build());
        addRenderableWidget(Button.builder(preference(), button -> {
            ClientMultimedia.cyclePreference();
            button.setMessage(preference());
        }).bounds(width / 2 - 127, 144, 254, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(width / 2 - 65, height - 27, 130, 20).build());
        tick();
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
        share.active = ClientMultimediaVideo.sharing() || ClientMultimediaVideo.canShare(ClientMultimedia.video());
        share.setMessage(state("media_game", ClientMultimediaVideo.sharing()));
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xffffffff);
        graphics.drawCenteredString(font, ClientBridge.text("media_status",
                provider(ClientMultimedia.activeProvider(), "media_idle"),
                ClientBridge.text(ClientMultimedia.connected(Medium.VIDEO) ? "media_connected" : "media_idle")),
                width / 2, 23, 0xffcccccc);
        graphics.drawCenteredString(font, ClientBridge.text("media_ptt", BridgeKeyControls.talkMapping().getTranslatedKeyMessage()),
                width / 2, 35, 0xffcccccc);
        var preferred = ClientMultimedia.preferred();
        if (ClientMultimedia.error() != null)
            graphics.drawCenteredString(font, ClientBridge.text("media_audio_error", ClientMultimedia.error()), width / 2, 167, 0xffffaaaa);
        else if (preferred != null && !ClientMultimedia.providerAvailable(preferred))
            graphics.drawCenteredString(font, ClientBridge.text("media_provider_unavailable", provider(preferred, "media_idle")), width / 2, 167, 0xffffaaaa);
        int w = ClientMultimediaVideo.videoWidth(), h = ClientMultimediaVideo.videoHeight();
        if (w == 0 || height < 212) return;
        double scale = Math.min((width - 16.0) / w, (height - 214.0) / h);
        int drawnW = Math.max(1, (int) (w * scale)), drawnH = Math.max(1, (int) (h * scale));
        graphics.blit(RenderPipelines.GUI_TEXTURED, ClientMultimediaVideo.TEXTURE, (width - drawnW) / 2, 181,
                0, 0, drawnW, drawnH, w, h, w, h);
    }

    @Override public void removed() { ClientMultimediaVideo.viewing(false); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
