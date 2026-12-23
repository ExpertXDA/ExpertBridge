package dev.expertbridge.client;

import dev.expertbridge.core.MultimediaClientLink;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

final class BridgeVideoSourceScreen extends Screen {
    private final Screen parent;
    private final MultimediaClientLink link;
    private final UUID fixedChannel;
    private List<VideoCapture.Source> sources = List.of(VideoCapture.GAME);
    private boolean discovering = true;
    private int sourceIndex;
    private UUID channel;
    private VideoCapture.Quality quality = VideoCapture.Quality.STANDARD;
    private Button sourceButton;
    private Button nextSource;
    private Button previousSource;
    private Button channelButton;
    private Button start;
    private Button previewButton;
    private LocalVideoPreview preview;
    private int panelWidth;

    BridgeVideoSourceScreen(Screen parent, MultimediaClientLink link) {
        this(parent, link, null);
    }

    BridgeVideoSourceScreen(Screen parent, MultimediaClientLink link, UUID fixedChannel) {
        super(ClientBridge.text("media_capture_choose"));
        this.fixedChannel = fixedChannel;
        this.parent = parent;
        this.link = link;
        var channels = ClientMultimediaVideo.publishers(link);
        channel = fixedChannel != null ? fixedChannel : channels.size() == 1 ? channels.getFirst() : null;
        Thread.startVirtualThread(() -> {
            List<VideoCapture.Source> found = VideoCapture.sources();
            net.minecraft.client.Minecraft.getInstance().execute(() -> {
                sources = found;
                discovering = false;
            });
        });
    }

    @Override protected void init() {
        panelWidth = Math.min(360, width - 24);
        int left = (width - panelWidth) / 2;
        previousSource = addRenderableWidget(Button.builder(Component.literal("<"), button -> cycleSource(-1))
                .bounds(left, 50, 20, 20).build());
        sourceButton = addRenderableWidget(Button.builder(sourceLabel(), button -> cycleSource(1))
                .bounds(left + 24, 50, panelWidth - 48, 20).build());
        nextSource = addRenderableWidget(Button.builder(Component.literal(">"), button -> cycleSource(1))
                .bounds(left + panelWidth - 20, 50, 20, 20).build());
        channelButton = addRenderableWidget(Button.builder(channelLabel(), button -> cycleChannel())
                .bounds(left, 74, panelWidth, 20).build());
        addRenderableWidget(Button.builder(qualityLabel(), button -> {
            quality = quality == VideoCapture.Quality.STANDARD ? VideoCapture.Quality.HIGH : VideoCapture.Quality.STANDARD;
            button.setMessage(qualityLabel());
        }).bounds(left, 98, panelWidth, 20).build());
        previewButton = addRenderableWidget(Button.builder(ClientBridge.text("media_capture_preview"), button -> previewSource())
                .bounds(left, 122, panelWidth, 20).build());
        start = addRenderableWidget(Button.builder(ClientBridge.text("media_capture_start"), button -> startSharing())
                .bounds(left, height - 28, panelWidth / 2 - 3, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(left + panelWidth / 2 + 3, height - 28, panelWidth / 2 - 3, 20).build());
        tick();
    }

    @Override public void tick() {
        List<UUID> channels = ClientMultimediaVideo.publishers(link);
        if (fixedChannel == null && channel != null && !channels.contains(channel)) channel = null;
        previousSource.active = nextSource.active = sourceButton.active = sources.size() > 1;
        channelButton.active = fixedChannel == null && !channels.isEmpty();
        if (preview != null) preview.tick(minecraft);
        boolean preparing = preview != null && preview.running();
        previewButton.active = sources.get(sourceIndex) != VideoCapture.GAME && !preparing;
        start.active = channel != null && link == ClientMultimedia.video() && allowedSource() && !preparing;
        sourceButton.setMessage(sourceLabel());
        channelButton.setMessage(channelLabel());
    }

    private boolean allowedSource() {
        return channel != null && link.videoGrantGeneration(channel, sources.get(sourceIndex).input()) != 0;
    }

    private Component sourceLabel() {
        String label = sources.get(sourceIndex).label().getString();
        if (font.width(label) > panelWidth - 60)
            label = font.plainSubstrByWidth(label, panelWidth - 66) + "…";
        return Component.literal(label);
    }

    private Component channelLabel() {
        return channel == null ? ClientBridge.text("media_capture_room_choose")
                : ClientBridge.text("media_capture_room", channel.toString().substring(0, 12));
    }

    private Component qualityLabel() {
        var settings = quality.settings();
        return ClientBridge.text("media_capture_quality", settings.height(), settings.fps());
    }

    private void previewSource() {
        var source = sources.get(sourceIndex);
        if (source == VideoCapture.GAME || preview != null && preview.running()) return;
        closePreview();
        preview = new LocalVideoPreview(source);
    }

    private void startSharing() {
        if (link != ClientMultimedia.video() || preview != null && preview.running()) return;
        if (ClientMultimediaVideo.share(link, channel, sources.get(sourceIndex), quality)) {
            minecraft.setScreen(fixedChannel == null ? null : parent);
        }
    }

    private void cycleSource(int step) {
        closePreview();
        sourceIndex = Math.floorMod(sourceIndex + step, sources.size());
        sourceButton.setMessage(sourceLabel());
    }

    private void cycleChannel() {
        List<UUID> channels = ClientMultimediaVideo.publishers(link);
        if (!channels.isEmpty()) {
            int current = channel == null ? -1 : channels.indexOf(channel);
            channel = channels.get((current + 1) % channels.size());
            channelButton.setMessage(channelLabel());
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 14, 0xffffffff);
        if (discovering)
            graphics.drawCenteredString(font, ClientBridge.text("media_capture_searching"), width / 2, 35, 0xffaaaaaa);
        String notice = "media_capture_audio_off";
        if (link != ClientMultimedia.video() || !ClientMultimediaVideo.canShare(link))
            notice = "media_capture_no_access";
        else if (channel != null && !allowedSource()) notice = "media_capture_source_blocked";
        else if (preview != null && preview.failed()) notice = "media_capture_preview_failed";
        graphics.drawCenteredString(font, ClientBridge.text(notice), width / 2, 149,
                notice.equals("media_capture_audio_off") ? 0xffcccccc : 0xffffaaaa);
        if (preview == null || preview.failed()) return;
        int viewHeight = height - 201;
        if (preview.width() == 0 || viewHeight < 12) return;
        double scale = Math.min(panelWidth / (double) preview.width(), viewHeight / (double) preview.height());
        int drawnWidth = Math.max(1, (int) (preview.width() * scale));
        int drawnHeight = Math.max(1, (int) (preview.height() * scale));
        graphics.blit(RenderPipelines.GUI_TEXTURED, LocalVideoPreview.TEXTURE, (width - drawnWidth) / 2, 165,
                0, 0, drawnWidth, drawnHeight, preview.width(), preview.height(), preview.width(), preview.height());
    }

    private void closePreview() {
        if (preview != null) preview.close();
        preview = null;
    }

    @Override public void removed() { closePreview(); }
    RemoteUiScreen remoteParent() { return parent instanceof RemoteUiScreen remote ? remote : null; }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
