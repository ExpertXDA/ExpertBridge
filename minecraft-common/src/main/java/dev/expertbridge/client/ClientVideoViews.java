package dev.expertbridge.client;

import dev.expertbridge.api.UiLiveVideo;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.H264AccessUnit;
import dev.expertbridge.core.MultimediaClientLink;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** Decodes recent frames off-thread and uploads one picture per source on each render frame. */
final class ClientVideoViews {
    private static final int MAX_VIEWS = 4;
    private static final int MAX_REQUESTS = 8;
    private static final int MAX_EXTRA_PICTURES = 2;
    private static final int MAX_EXTRA_PICTURE_BYTES = H264AccessUnit.MAX_WIDTH * H264AccessUnit.MAX_HEIGHT * 3 / 2;
    private static final long REQUEST_TIMEOUT = 350_000_000L;
    private static final long VIEW_TIMEOUT = 2_000_000_000L;
    private static final long DECODE_JITTER = 40_000_000L;
    private static final long PRESENT_JITTER = 60_000_000L;
    private static final long CADENCE_SAMPLE = 500_000_000L;
    private final Object inbox = new Object();
    private final LinkedHashMap<Key, Decoder> codecs = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Waiting> pending = new LinkedHashMap<>();
    private final LinkedHashMap<Key, ArrayDeque<Picture>> ready = new LinkedHashMap<>();
    private final ArrayDeque<byte[]> pixelBuffers = new ArrayDeque<>();
    private final LinkedHashMap<Key, StreamCadence> admitted = new LinkedHashMap<>();
    private final LinkedHashSet<Key> revoked = new LinkedHashSet<>();
    private final LinkedHashMap<Key, Tile> tiles = new LinkedHashMap<>();
    private final LinkedHashMap<UiLiveVideo, Long> requests = new LinkedHashMap<>();
    private boolean viewing;
    private boolean decoding;
    private Key decodingKey;
    private long generation;
    private int extraPictures;
    private int extraPictureBytes;
    private volatile boolean screen;
    private volatile boolean frameReady;
    private volatile Key overlay;

    record Key(MultimediaClientLink link, UUID channel, UUID source, long grant) { }

    record Tile(Key key, Identifier texture, LiveVideoTexture image, int width, int height, long received) { }

    private record Decoder(LiveVideoCodec codec, boolean hardware) { }

    record Pending(Format format, byte[] payload, long received, long generation) { }

    record Waiting(Pending previous, Pending latest) {
        static Waiting add(Waiting queued, Pending incoming) {
            var latest = queued == null ? null : queued.latest();
            // One extra encoded IDR absorbs short decode stalls without retaining extra pixel buffers.
            boolean retain = latest != null && latest.format() == Format.H264_IDR && incoming.format() == Format.H264_IDR
                    && incoming.received() - latest.received() < DECODE_JITTER;
            return new Waiting(retain ? latest : null, incoming);
        }

        Pending next(long now) {
            return previous != null && now - previous.received() < DECODE_JITTER ? previous : latest;
        }
    }

    private record Picture(Key key, int width, int height, boolean planar, byte[] pixels, long received) { }

    static final class StreamCadence {
        private long received;
        private long sampleStart;
        private int intervals;
        private int renderLimit;

        StreamCadence(long now) {
            received = sampleStart = now;
        }

        void observe(long now) {
            if (now - received >= REQUEST_TIMEOUT) {
                sampleStart = now;
                intervals = 0;
                renderLimit = 0;
            } else {
                intervals++;
                long elapsed = now - sampleStart;
                if (elapsed >= CADENCE_SAMPLE) {
                    // Measure a window of arrivals so short delivery bursts do not change the render tier.
                    long fps = intervals * 1_000_000_000L / elapsed;
                    renderLimit = renderLimit(fps);
                    sampleStart = now;
                    intervals = 0;
                }
            }
            received = now;
        }

        int currentLimit(long now) {
            return now - received < REQUEST_TIMEOUT ? renderLimit : 0;
        }

        private static int renderLimit(long fps) {
            if (fps >= 45) return 120;
            if (fps >= 34) return 90;
            if (fps >= 23) return 60;
            if (fps >= 15) return 45;
            if (fps >= 9) return 30;
            return fps >= 4 ? 15 : 0;
        }
    }

    void offer(MultimediaClientLink link, MultimediaClientLink.Output output) {
        VideoPipelineMetrics.received();
        var key = new Key(link, output.channel(), output.source(), link.grantGeneration(output.channel()));
        synchronized (inbox) {
            long now = System.nanoTime();
            if (!wanted(key, now) || !hasGrant(key, link)) return;
            var cadence = admitted.get(key);
            if (cadence == null) {
                if (admitted.size() >= MAX_VIEWS) return;
                admitted.put(key, new StreamCadence(now));
            } else {
                cadence.observe(now);
            }
            var incoming = new Pending(output.frame().format(), output.frame().payload(), now, generation);
            pending.put(key, Waiting.add(pending.get(key), incoming));
            VideoPipelineMetrics.admitted();
            if (!decoding) {
                decoding = true;
                Thread.startVirtualThread(this::decode);
            }
        }
    }

    void revoke(MultimediaClientLink link, UUID channel, UUID source) {
        var key = new Key(link, channel, source, link.grantGeneration(channel));
        synchronized (inbox) {
            var cadence = admitted.get(key);
            if (cadence == null) return;
            revoked.add(key);
            cadence.received = System.nanoTime() - VIEW_TIMEOUT;
            pending.remove(key);
            discardReady(ready.remove(key));
            closeDecoder(key);
            if (key.equals(decodingKey)) decodingKey = null;
        }
    }

    private void decode() {
        while (true) {
            Key key;
            Pending frame;
            synchronized (inbox) {
                var entry = pending.pollFirstEntry();
                if (entry == null) {
                    decoding = false;
                    return;
                }
                key = entry.getKey();
                decodingKey = key;
                var waiting = entry.getValue();
                frame = waiting.next(System.nanoTime());
                if (frame == waiting.previous()) {
                    pending.put(key, new Waiting(null, waiting.latest()));
                }
            }
            var picture = read(key, frame);
            synchronized (inbox) {
                if (picture != null && decodingCurrent(key, frame)) {
                    VideoPipelineMetrics.decoded();
                    queuePicture(picture);
                    frameReady = true;
                }
                decodingKey = null;
            }
        }
    }

    private Picture read(Key key, Pending frame) {
        if (frame.format() == Format.H264_IDR) return readH264(key, frame);
        synchronized (inbox) { closeDecoder(key); }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(frame.payload()))) {
            var readers = ImageIO.getImageReadersByFormatName("JPEG");
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 1280 || height > 720) return null;
                var image = reader.read(0);
                byte[] rgba = pixels(width * height * 4);
                var rgb = image.getRGB(0, 0, width, height, null, 0, width);
                for (int i = 0, j = 0; i < rgb.length; i++) {
                    rgba[j++] = (byte) (rgb[i] >>> 16);
                    rgba[j++] = (byte) (rgb[i] >>> 8);
                    rgba[j++] = (byte) rgb[i];
                    rgba[j++] = (byte) 255;
                }
                return new Picture(key, width, height, false, rgba, frame.received());
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private Picture readH264(Key key, Pending frame) {
        if (!H264AccessUnit.valid(frame.payload())) return null;
        var size = H264AccessUnit.size(frame.payload());
        boolean hardware = LiveVideoCodec.hardwareDecode();
        Decoder decoder;
        synchronized (inbox) {
            decoder = codecs.get(key);
            if (decoder != null) {
                hardware = decoder.hardware();
                if (!decoder.codec().size().equals(size)) {
                    closeDecoder(key);
                    decoder = null;
                }
            }
        }
        while (true) {
            try {
                boolean opened = decoder == null;
                if (opened) {
                    decoder = new Decoder(LiveVideoCodec.decoder(size, hardware), hardware);
                    synchronized (inbox) {
                        if (!decodingCurrent(key, frame)) {
                            decoder.codec().close();
                            return null;
                        }
                        codecs.put(key, decoder);
                    }
                }
                var pixels = pixels(size.width() * size.height() * 3 / 2);
                decoder.codec().decode(frame.payload(), pixels);
                if (opened) LiveVideoCodec.report(hardware ? "Decoding H.264 with NVDEC" : "Decoding H.264 in software");
                return new Picture(key, size.width(), size.height(), true, pixels, frame.received());
            } catch (IOException | RuntimeException failure) {
                synchronized (inbox) {
                    if (decoder != null && codecs.remove(key, decoder)) decoder.codec().close();
                    if (!decodingCurrent(key, frame)) return null;
                }
                if (!hardware) {
                    key.link().useJpegOnly();
                    return null;
                }
                hardware = false;
                decoder = null;
            }
        }
    }

    private boolean decodingCurrent(Key key, Pending frame) {
        return key.equals(decodingKey) && viewing && frame.generation() == generation
                && admitted.containsKey(key) && !revoked.contains(key) && hasGrant(key, key.link());
    }

    private void closeDecoder(Key key) {
        var decoder = codecs.remove(key);
        if (decoder != null) decoder.codec().close();
    }

    void tick(Minecraft client, MultimediaClientLink link) {
        long now = System.nanoTime();
        List<Key> discarded;
        synchronized (inbox) {
            discarded = List.copyOf(revoked);
            revoked.clear();
        }
        for (var key : discarded) {
            release(client, key);
            if (key.equals(overlay)) overlay = null;
        }
        for (var tile : List.copyOf(tiles.values())) {
            if (!current(tile.key(), link) || now - tile.received() >= VIEW_TIMEOUT) release(client, tile.key());
        }
        List<Key> obsolete;
        synchronized (inbox) {
            requests.values().removeIf(last -> now - last >= REQUEST_TIMEOUT);
            admitted.entrySet().removeIf(entry -> !wanted(entry.getKey(), now)
                    || !hasGrant(entry.getKey(), link) || now - entry.getValue().received >= VIEW_TIMEOUT);
            for (var key : List.copyOf(codecs.keySet())) if (!admitted.containsKey(key)) closeDecoder(key);
            obsolete = tiles.keySet().stream().filter(key -> !admitted.containsKey(key)).toList();
            pending.keySet().retainAll(admitted.keySet());
            ready.entrySet().removeIf(entry -> {
                if (admitted.containsKey(entry.getKey())) return false;
                discardReady(entry.getValue());
                return true;
            });
        }
        for (var key : obsolete) release(client, key);
        if (overlay != null && !tiles.containsKey(overlay)) overlay = null;
        refreshViewing();
    }

    void present(Minecraft client) {
        if (!frameReady) return;
        long now = System.nanoTime();
        List<Picture> decoded;
        synchronized (inbox) {
            decoded = new ArrayList<>(ready.size());
            frameReady = false;
            for (var pictures : ready.values()) {
                while (pictures.size() > 1 && now - pictures.getFirst().received() >= PRESENT_JITTER)
                    recycle(takeReady(pictures));
                var picture = takeReady(pictures);
                if (picture != null) decoded.add(picture);
                if (!pictures.isEmpty()) frameReady = true;
            }
        }
        var link = ClientMultimedia.video();
        for (var picture : decoded) {
            try {
                if (now - picture.received() < VIEW_TIMEOUT && current(picture.key(), link)) upload(client, picture);
            } finally {
                synchronized (inbox) { recycle(picture); }
            }
        }
    }

    private void queuePicture(Picture picture) {
        var pictures = ready.computeIfAbsent(picture.key(), ignored -> new ArrayDeque<>(3));
        var first = pictures.peekFirst();
        if (first != null) {
            if (picture.planar() && first.planar()
                    && picture.width() == first.width() && picture.height() == first.height()
                    && System.nanoTime() - first.received() < PRESENT_JITTER) {
                // Share the memory equivalent of one 1440p NV12 frame across all watched streams.
                int bytes = picture.pixels().length;
                if (extraPictures >= MAX_EXTRA_PICTURES || extraPictureBytes + bytes > MAX_EXTRA_PICTURE_BYTES)
                    recycle(takeReady(pictures));
                if (!pictures.isEmpty()) {
                    extraPictures++;
                    extraPictureBytes += bytes;
                }
            } else {
                discardReady(pictures);
            }
        }
        pictures.addLast(picture);
    }

    private Picture takeReady(ArrayDeque<Picture> pictures) {
        boolean extra = pictures.size() > 1;
        var picture = pictures.pollFirst();
        if (extra) {
            extraPictures--;
            extraPictureBytes -= picture.pixels().length;
        }
        return picture;
    }

    private void discardReady(ArrayDeque<Picture> pictures) {
        if (pictures == null) return;
        while (!pictures.isEmpty()) recycle(takeReady(pictures));
    }

    private byte[] pixels(int length) {
        synchronized (inbox) {
            for (var buffers = pixelBuffers.iterator(); buffers.hasNext(); ) {
                byte[] buffer = buffers.next();
                if (buffer.length != length) continue;
                buffers.remove();
                return buffer;
            }
        }
        return new byte[length];
    }

    private void recycle(Picture picture) {
        if (picture == null) return;
        if (pixelBuffers.size() == MAX_VIEWS) pixelBuffers.removeLast();
        pixelBuffers.addFirst(picture.pixels());
    }

    private boolean wanted(Key key, long now) {
        if (screen || key.equals(overlay)) return true;
        return requests.entrySet().stream().anyMatch(entry ->
                now - entry.getValue() < REQUEST_TIMEOUT && matches(entry.getKey(), key));
    }

    private static boolean matches(UiLiveVideo video, Key key) {
        return video.channel().equals(key.channel()) && (video.source() == null || video.source().equals(key.source()));
    }

    private boolean current(Key key, MultimediaClientLink link) {
        synchronized (inbox) {
            return !revoked.contains(key) && hasGrant(key, link);
        }
    }

    private static boolean hasGrant(Key key, MultimediaClientLink link) {
        return key.link() == link && link.canReceive(key.channel(), key.grant());
    }

    private void upload(Minecraft client, Picture frame) {
        var key = frame.key();
        var tile = tiles.get(key);
        if (tile != null && (tile.width() != frame.width() || tile.height() != frame.height()
                || tile.image().planar() != frame.planar())) {
            release(client, key);
            tile = null;
        }
        if (tile == null) {
            if (tiles.size() >= MAX_VIEWS) return;
            var id = Identifier.fromNamespaceAndPath("expertbridge", "live_video/" + key.channel() + "/" + key.source());
            var image = new LiveVideoTexture(frame.width(), frame.height(), frame.planar());
            client.getTextureManager().register(id, image);
            tile = new Tile(key, id, image, frame.width(), frame.height(), frame.received());
        }
        tile.image().upload(frame.pixels());
        VideoPipelineMetrics.presented();
        tiles.put(key, new Tile(key, tile.texture(), tile.image(), frame.width(), frame.height(), frame.received()));
    }

    List<Tile> tiles() { return tiles.values().stream().filter(tile -> current(tile.key(), tile.key().link())).toList(); }

    boolean hasFrames() { return !tiles.isEmpty(); }

    int videoRenderLimit() {
        if (tiles.isEmpty()) return 0;
        long now = System.nanoTime();
        int limit = 0;
        synchronized (inbox) {
            for (var key : tiles.keySet()) {
                var cadence = admitted.get(key);
                if (cadence != null && !revoked.contains(key) && hasGrant(key, key.link()))
                    limit = Math.max(limit, cadence.currentLimit(now));
            }
        }
        return limit;
    }

    void screen(boolean open) {
        screen = open;
        refreshViewing();
    }

    boolean hasOverlay() { return overlay != null; }

    void toggleOverlay(Key wanted) {
        overlay = overlay == null && tiles.containsKey(wanted) ? wanted : null;
        refreshViewing();
    }

    boolean floatVideo(UiLiveVideo view) {
        if (!view.overlayOnClose() || ClientMultimediaVideo.sharing()) return false;
        var link = ClientMultimedia.video();
        if (link == null) return false;
        synchronized (inbox) {
            var lastViewed = requests.get(view);
            if (lastViewed == null || System.nanoTime() - lastViewed >= REQUEST_TIMEOUT) return false;
        }
        for (var tile : tiles.values()) {
            if (matches(view, tile.key()) && current(tile.key(), link)) {
                overlay = tile.key();
                refreshViewing();
                return true;
            }
        }
        return false;
    }

    void renderOverlay(GuiGraphics graphics) {
        var tile = tiles.get(overlay);
        if (tile == null || !current(tile.key(), tile.key().link())) return;
        int width = Math.min(140, graphics.guiWidth() / 3);
        int height = Math.max(1, (int) (width * Math.min(.60, tile.height() / (double) tile.width())));
        int x = graphics.guiWidth() - width - 8;
        int y = Math.max(8, graphics.guiHeight() - 55 - height);
        drawOverlay(graphics, tile, x, y, width, height);
    }

    void renderOverlayInMargin(GuiGraphics graphics, int contentTop, int contentBottom) {
        var tile = tiles.get(overlay);
        if (tile == null || !current(tile.key(), tile.key().link())) return;
        int bottomMargin = graphics.guiHeight() - contentBottom;
        int available = Math.max(contentTop, bottomMargin) - 12;
        if (available < 24) return;
        double aspect = tile.width() / (double) tile.height();
        int width = Math.max(1, Math.min(Math.min(140, graphics.guiWidth() / 3), (int) (available * aspect)));
        int height = Math.max(1, Math.min(available, (int) (width / aspect)));
        int y = contentTop >= bottomMargin ? 6 : graphics.guiHeight() - height - 6;
        drawOverlay(graphics, tile, graphics.guiWidth() - width - 8, y, width, height);
    }

    private static void drawOverlay(GuiGraphics graphics, Tile tile, int x, int y, int width, int height) {
        graphics.fill(x - 2, y - 2, x + width + 2, y + height + 2, 0xee101827);
        draw(graphics, tile, x, y, width, height);
    }

    void renderEmbedded(GuiGraphics graphics, UiLiveVideo view, String fallback, boolean visible,
                        int x, int y, int width, int height, int background, int textColor) {
        graphics.fill(x, y, x + width, y + height, background);
        var tile = visible ? request(view) : null;
        if (tile != null) {
            if (view.overlayOnClose() && tile.key().equals(overlay)) overlay = null;
            draw(graphics, tile, x, y, width, height);
            return;
        }
        var font = Minecraft.getInstance().font;
        graphics.drawString(font, font.plainSubstrByWidth(fallback, Math.max(0, width - 8)),
                x + 4, y + Math.max(0, (height - font.lineHeight) / 2), textColor);
    }

    Tile request(UiLiveVideo view) {
        var link = ClientMultimedia.video();
        if (link != null && link.canReceive(view.channel(), link.grantGeneration(view.channel()))
                && !ClientMultimediaVideo.sharing()) {
            synchronized (inbox) {
                if (requests.containsKey(view) || requests.size() < MAX_REQUESTS) {
                    requests.put(view, System.nanoTime());
                    viewing(true);
                }
            }
            for (var tile : tiles.values()) {
                if (matches(view, tile.key()) && current(tile.key(), link)) return tile;
            }
        }
        return null;
    }

    static void draw(GuiGraphics graphics, Tile tile, int x, int y, int width, int height) {
        double scale = Math.min(width / (double) tile.width(), height / (double) tile.height());
        int drawnWidth = Math.max(1, (int) (tile.width() * scale));
        int drawnHeight = Math.max(1, (int) (tile.height() * scale));
        graphics.blit(RenderPipelines.GUI_TEXTURED, tile.texture(), x + (width - drawnWidth) / 2,
                y + (height - drawnHeight) / 2, 0, 0, drawnWidth, drawnHeight,
                tile.width(), tile.height(), tile.width(), tile.height());
    }

    void reset() {
        screen = false;
        overlay = null;
        synchronized (inbox) {
            requests.clear();
            viewing(false);
        }
    }

    private void refreshViewing() {
        synchronized (inbox) {
            viewing(screen || overlay != null || !requests.isEmpty());
        }
    }

    private void viewing(boolean value) {
        synchronized (inbox) {
            if (viewing == value) return;
            viewing = value;
            generation++;
            pending.clear();
            ready.clear();
            extraPictures = 0;
            extraPictureBytes = 0;
            pixelBuffers.clear();
            frameReady = false;
            admitted.clear();
            for (var key : List.copyOf(codecs.keySet())) closeDecoder(key);
            revoked.clear();
        }
        if (!value) {
            var client = Minecraft.getInstance();
            for (var key : List.copyOf(tiles.keySet())) release(client, key);
        }
    }

    private void release(Minecraft client, Key key) {
        var tile = tiles.remove(key);
        if (tile != null) {
            MeshMaterials.release(tile.texture());
            client.getTextureManager().release(tile.texture());
        }
    }
}
