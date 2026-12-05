package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.expertbridge.api.UiLiveVideo;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.H264AccessUnit;
import dev.expertbridge.core.MultimediaClientLink;
import java.io.ByteArrayInputStream;
import java.io.IOException;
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
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Keeps one recent frame per visible source. Decoding runs off-thread, textures live on the render thread. */
final class ClientVideoViews {
    private static final int MAX_VIEWS = 4;
    private static final int MAX_REQUESTS = 8;
    private static final long REQUEST_TIMEOUT = 350_000_000L;
    private static final long VIEW_TIMEOUT = 2_000_000_000L;
    private final Object inbox = new Object();
    private final LinkedHashMap<Key, Decoder> codecs = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Pending> pending = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Picture> ready = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Long> admitted = new LinkedHashMap<>();
    private final LinkedHashSet<Key> revoked = new LinkedHashSet<>();
    private final LinkedHashMap<Key, Tile> tiles = new LinkedHashMap<>();
    private final LinkedHashMap<UiLiveVideo, Long> requests = new LinkedHashMap<>();
    private boolean viewing;
    private boolean decoding;
    private Key decodingKey;
    private long generation;
    private volatile boolean screen;
    private volatile Key overlay;

    record Key(MultimediaClientLink link, UUID channel, UUID source, long grant) { }

    record Tile(Key key, Identifier texture, DynamicTexture image, int width, int height, long received) { }

    private record Decoder(LiveVideoCodec codec, boolean hardware) { }

    private record Pending(Format format, byte[] payload, long received, long generation) { }

    private record Picture(Key key, int width, int height, int[] pixels, long received) { }

    void offer(MultimediaClientLink link, MultimediaClientLink.Output output) {
        var key = new Key(link, output.channel(), output.source(), link.grantGeneration(output.channel()));
        synchronized (inbox) {
            long now = System.nanoTime();
            if (!wanted(key, now) || !hasGrant(key, link)) return;
            if (!admitted.containsKey(key) && admitted.size() >= MAX_VIEWS) return;
            admitted.put(key, now);
            pending.put(key, new Pending(output.frame().format(), output.frame().payload(), now, generation));
            if (!decoding) {
                decoding = true;
                Thread.startVirtualThread(this::decode);
            }
        }
    }

    void revoke(MultimediaClientLink link, UUID channel, UUID source) {
        var key = new Key(link, channel, source, link.grantGeneration(channel));
        synchronized (inbox) {
            if (!admitted.containsKey(key)) return;
            revoked.add(key);
            admitted.put(key, System.nanoTime() - VIEW_TIMEOUT);
            pending.remove(key);
            ready.remove(key);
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
                frame = entry.getValue();
            }
            var picture = read(key, frame);
            synchronized (inbox) {
                if (picture != null && key.equals(decodingKey) && viewing && frame.generation() == generation
                        && admitted.containsKey(key)) ready.put(key, picture);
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
                return new Picture(key, width, height, image.getRGB(0, 0, width, height, null, 0, width), frame.received());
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
                var pixels = decoder.codec().decode(frame.payload());
                if (opened) LiveVideoCodec.report(hardware ? "Decoding H.264 with NVDEC" : "Decoding H.264 in software");
                return new Picture(key, size.width(), size.height(), pixels, frame.received());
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
        List<Picture> decoded;
        List<Key> obsolete;
        synchronized (inbox) {
            requests.values().removeIf(last -> now - last >= REQUEST_TIMEOUT);
            admitted.entrySet().removeIf(entry -> !wanted(entry.getKey(), now)
                    || !hasGrant(entry.getKey(), link) || now - entry.getValue() >= VIEW_TIMEOUT);
            for (var key : List.copyOf(codecs.keySet())) if (!admitted.containsKey(key)) closeDecoder(key);
            obsolete = tiles.keySet().stream().filter(key -> !admitted.containsKey(key)).toList();
            pending.keySet().retainAll(admitted.keySet());
            ready.keySet().retainAll(admitted.keySet());
            decoded = new ArrayList<>(ready.values());
            ready.clear();
        }
        for (var key : obsolete) release(client, key);
        for (var picture : decoded) if (now - picture.received() < VIEW_TIMEOUT && current(picture.key(), link)) upload(client, picture);
        if (overlay != null && !tiles.containsKey(overlay)) overlay = null;
        refreshViewing();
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
        if (tile != null && (tile.width() != frame.width() || tile.height() != frame.height())) {
            release(client, key);
            tile = null;
        }
        if (tile == null) {
            if (tiles.size() >= MAX_VIEWS) return;
            var id = Identifier.fromNamespaceAndPath("expertbridge", "live_video/" + key.channel() + "/" + key.source());
            var image = new DynamicTexture(() -> "ExpertBridge live video", new NativeImage(frame.width(), frame.height(), false));
            client.getTextureManager().register(id, image);
            tile = new Tile(key, id, image, frame.width(), frame.height(), frame.received());
        }
        var pixels = tile.image().getPixels();
        for (int i = 0; i < frame.pixels().length; i++) pixels.setPixel(i % frame.width(), i / frame.width(), frame.pixels()[i]);
        tile.image().upload();
        tiles.put(key, new Tile(key, tile.texture(), tile.image(), frame.width(), frame.height(), frame.received()));
    }

    List<Tile> tiles() { return tiles.values().stream().filter(tile -> current(tile.key(), tile.key().link())).toList(); }

    boolean hasFrames() { return !tiles.isEmpty(); }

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
