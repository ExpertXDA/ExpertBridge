package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import dev.expertbridge.core.MultimediaClientLink.Diagnostics;
import dev.expertbridge.core.MultimediaClientLink.LinkState;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class BridgeMediaDiagnosticsScreen extends Screen {
    private static final long SAMPLE_NANOS = TimeUnit.SECONDS.toNanos(1);

    private final Screen parent;
    private final Meter audio = new Meter();
    private final Meter video = new Meter();
    private List<VoiceInput.Device> devices;
    private final List<Row> rows = new ArrayList<>(5);
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int rowHeight;
    private boolean showDetails;

    BridgeMediaDiagnosticsScreen(Screen parent) {
        super(ClientBridge.text("media_diagnostics"));
        this.parent = parent;
        Thread.startVirtualThread(() -> {
            List<VoiceInput.Device> found;
            try { found = VoiceInput.devices(); }
            catch (RuntimeException unavailable) { found = List.of(); }
            var result = found;
            net.minecraft.client.Minecraft.getInstance().execute(() -> devices = result);
        });
    }

    private record Row(String label, Component state, Component detail, int color) { }

    @Override protected void init() {
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        panelWidth = Math.min(344, width - 16);
        showDetails = height >= 148;
        rowHeight = showDetails ? Math.clamp((height - 48) / 5, 20, 23) : 15;
        panelHeight = 48 + rowHeight * 5;
        panelX = (width - panelWidth) / 2;
        panelY = Math.max(0, (height - panelHeight) / 2);
        var back = new BridgeButton(panelX + panelWidth - 80, panelY + panelHeight - 22,
                70, 16, ClientBridge.text("close"), theme.interactive(), button -> onClose());
        back.flat(true);
        back.presentation(BridgeMultimediaScreen.SETTINGS_STYLE, false, false);
        addRenderableWidget(back);
        tick();
    }

    @Override public void tick() {
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        var active = ClientMultimedia.activeProvider();
        var preferred = ClientMultimedia.preferred();
        int providerColor = preferred != null && !ClientMultimedia.providerAvailable(preferred)
                ? theme.error() : active == null ? theme.muted() : theme.success();
        var state = preferred != null && !ClientMultimedia.providerAvailable(preferred)
                ? ClientBridge.text("media_provider_unavailable", BridgeMultimediaScreen.provider(preferred, "media_idle"))
                : BridgeMultimediaScreen.provider(active, "media_idle");
        var available = new ArrayList<String>(3);
        for (var provider : Provider.values()) {
            if (ClientMultimedia.providerAvailable(provider)) available.add(shortProvider(provider));
        }
        Component availableText = available.isEmpty() ? Component.empty()
                : ClientBridge.text("media_diag_available", Component.literal(String.join(" · ", available)));

        rows.clear();
        rows.add(new Row("media_diag_provider", state, availableText, providerColor));
        rows.add(microphone(active));
        var device = minecraft.options.soundDevice().get();
        rows.add(new Row("media_diag_output", ClientBridge.text(ClientMultimedia.playbackFailed() ? "media_diag_device_error"
                : ClientMultimedia.listen() ? "media_on" : "media_off"),
                device.isEmpty() ? ClientBridge.text("media_mic_default") : Component.literal(device),
                ClientMultimedia.playbackFailed() ? theme.error() : theme.muted()));
        long now = System.nanoTime();
        rows.add(transport("media_diag_audio", ClientMultimedia.diagnostics(Medium.AUDIO), audio, now));
        rows.add(transport("media_diag_video", ClientMultimedia.diagnostics(Medium.VIDEO), video, now));
    }

    private Row microphone(Provider provider) {
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        if (provider != null && provider != Provider.NATIVE)
            return new Row("media_diag_mic", ClientBridge.text("media_diag_external"),
                    BridgeMultimediaScreen.provider(provider, "media_idle"), theme.muted());

        var selected = ClientMultimedia.inputSettings().device();
        var device = selected.isEmpty() ? ClientBridge.text("media_mic_default")
                : devices == null ? ClientBridge.text("media_mic_detecting")
                : devices.stream().filter(found -> found.id().equals(selected)).findFirst()
                        .<Component>map(found -> Component.literal(found.name()))
                        .orElseGet(() -> ClientBridge.text("media_mic_unavailable"));
        boolean failed = ClientMultimedia.microphoneFailed();
        String status = failed ? "media_diag_device_error" : ClientMultimedia.microphone() ? "media_diag_mic_ready" : "media_off";
        return new Row("media_diag_mic", ClientBridge.text(status), device, failed ? theme.error() : theme.muted());
    }

    private static String shortProvider(Provider value) {
        return switch (value) {
            case NATIVE -> "ExpertBridge";
            case SIMPLE_VOICE_CHAT -> "SVC";
            case PLASMO_VOICE -> "Plasmo Voice";
        };
    }

    private static Row transport(String label, Diagnostics link, Meter meter, long now) {
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        meter.update(link, now);
        if (link == null) return new Row(label, ClientBridge.text("media_idle"), Component.empty(), theme.muted());
        String status = switch (link.state()) {
            case CONNECTING -> "media_diag_connecting";
            case CONNECTED -> link.backlogged() ? "media_diag_congested" : "media_connected";
            case UNREACHABLE -> "media_diag_unreachable";
            case TLS_FAILED -> "media_diag_tls";
            case REJECTED -> "media_diag_rejected";
            case DISCONNECTED -> "media_diag_disconnected";
        };
        if (link.state() != LinkState.CONNECTED)
            return new Row(label, ClientBridge.text(status), Component.empty(),
                    link.state() == LinkState.CONNECTING ? theme.muted() : theme.error());

        var formats = formats(label, link);
        Component rates = meter.firstSample ? ClientBridge.text("media_diag_sampling")
                : ClientBridge.text("media_diag_rate", meter.receiveRate, meter.sendRate);
        if (!formats.isEmpty()) rates = rates.copy().append("  ·  ").append(formats);
        return new Row(label, ClientBridge.text(status), rates, link.backlogged() ? theme.error() : theme.success());
    }

    private static String formats(String label, Diagnostics link) {
        if (!label.equals("media_diag_video")) return "";
        String received = format(link.receivedFormat());
        String sent = format(link.sentFormat());
        if (received.isEmpty() || sent.isEmpty() || received.equals(sent)) return received.isEmpty() ? sent : received;
        return received + " ↓ · " + sent + " ↑";
    }

    private static String format(Format format) {
        if (format == null) return "";
        return switch (format) {
            case JPEG -> "JPEG";
            case H264_IDR -> "H.264";
            case PCM_16K_MONO -> "PCM 16 kHz";
            case PCM_48K_MONO -> "PCM 48 kHz";
        };
    }

    private static final class Meter {
        long sampledAt;
        long received;
        long sent;
        long receiveRate;
        long sendRate;
        boolean firstSample = true;

        void update(Diagnostics link, long now) {
            if (link == null || link.state() != LinkState.CONNECTED) {
                sampledAt = 0;
                firstSample = true;
                return;
            }
            if (sampledAt == 0 || link.receivedBytes() < received || link.sentBytes() < sent) {
                sampledAt = now;
                received = link.receivedBytes();
                sent = link.sentBytes();
                firstSample = true;
                return;
            }
            long elapsed = now - sampledAt;
            if (elapsed < SAMPLE_NANOS) return;
            receiveRate = Math.round((link.receivedBytes() - received) * 8_000_000.0 / elapsed);
            sendRate = Math.round((link.sentBytes() - sent) * 8_000_000.0 / elapsed);
            received = link.receivedBytes();
            sent = link.sentBytes();
            sampledAt = now;
            firstSample = false;
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        graphics.fill(0, 0, width, height, 0x66070e16);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, theme.background());
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 18, theme.panel());
        graphics.fill(panelX, panelY + 18, panelX + panelWidth, panelY + 19, theme.border());
        graphics.drawString(font, title, panelX + 8, panelY + 6, theme.text(), false);
        int right = panelX + panelWidth - 8;
        int left = panelX + 8;
        int y = panelY + 23;
        for (var row : rows) {
            var label = ClientBridge.text(row.label());
            graphics.drawString(font, label, left, y, theme.text(), false);
            var state = fit(row.state(), right - left - font.width(label) - 8);
            graphics.drawString(font, state, right - font.width(state), y, row.color(), false);
            if (showDetails && !row.detail().getString().isEmpty())
                graphics.drawString(font, fit(row.detail(), right - left), left, y + 11, theme.muted(), false);
            y += rowHeight;
        }
        super.render(graphics, mouseX, mouseY, delta);
    }

    private Component fit(Component text, int limit) {
        if (font.width(text) <= limit) return text;
        if (limit < font.width("…")) return Component.empty();
        return Component.literal(font.plainSubstrByWidth(text.getString(), limit - font.width("…")) + "…");
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
