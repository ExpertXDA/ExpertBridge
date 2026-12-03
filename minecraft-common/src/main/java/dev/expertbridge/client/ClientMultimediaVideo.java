package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.MultimediaClientLink;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** One on-demand video viewer and an explicitly enabled game-framebuffer source. */
final class ClientMultimediaVideo {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("expertbridge", "live_video");
    private static final long VIEW_TIMEOUT = 2_000_000_000L;
    private static final AtomicReference<Pending> PENDING = new AtomicReference<>();
    private static final AtomicReference<Picture> DECODED = new AtomicReference<>();
    private static final AtomicBoolean DECODING = new AtomicBoolean();
    private static final AtomicBoolean CAPTURING = new AtomicBoolean();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile boolean viewing;
    private static volatile long shareGeneration;
    private static volatile MultimediaClientLink sharing;
    private static UUID shareChannel;
    private static DynamicTexture texture;
    private static Picture visible;
    private static long captureAt;
    private static long indicatorAt;

    private record Pending(MultimediaClientLink link, MultimediaClientLink.Output output) { }
    private record Picture(MultimediaClientLink link, UUID channel, int width, int height, int[] pixels, long received) { }
    private ClientMultimediaVideo() { }

    static void offer(MultimediaClientLink link, MultimediaClientLink.Output output) {
        if (!viewing) return;
        PENDING.set(new Pending(link, output));
        if (DECODING.compareAndSet(false, true)) Thread.startVirtualThread(ClientMultimediaVideo::decode);
    }

    private static void decode() {
        try {
            Pending pending;
            while (viewing && (pending = PENDING.getAndSet(null)) != null) {
                var output = pending.output();
                try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(output.frame().payload()))) {
                    var readers = ImageIO.getImageReadersByFormatName("JPEG");
                    if (!readers.hasNext()) return;
                    var reader = readers.next();
                    try {
                        reader.setInput(input, true, true);
                        int w = reader.getWidth(0), h = reader.getHeight(0);
                        if (w < 1 || h < 1 || w > 1280 || h > 720) continue;
                        var image = reader.read(0);
                        DECODED.set(new Picture(pending.link(), output.channel(), w, h,
                                image.getRGB(0, 0, w, h, null, 0, w), System.nanoTime()));
                    } finally {
                        reader.dispose();
                    }
                } catch (IOException | RuntimeException ignored) {
                    // Invalid frames never reach texture allocation.
                }
            }
        } finally {
            DECODING.set(false);
            if (viewing && PENDING.get() != null && DECODING.compareAndSet(false, true))
                Thread.startVirtualThread(ClientMultimediaVideo::decode);
        }
    }

    static void tick(Minecraft client, MultimediaClientLink link) {
        var picture = DECODED.getAndSet(null);
        if (viewing && picture != null && picture.link() == link && link.access(picture.channel()).receive()) {
            if (texture != null && (visible.width() != picture.width() || visible.height() != picture.height())) release();
            if (texture == null) {
                texture = new DynamicTexture(() -> "ExpertBridge live video", new NativeImage(picture.width(), picture.height(), false));
                client.getTextureManager().register(TEXTURE, texture);
            }
            var pixels = texture.getPixels();
            for (int i = 0; i < picture.pixels().length; i++) pixels.setPixel(i % picture.width(), i / picture.width(), picture.pixels()[i]);
            texture.upload();
            visible = picture;
        }
        long now = System.nanoTime();
        if (visible != null && (visible.link() != link || !link.access(visible.channel()).receive() || now - visible.received() >= VIEW_TIMEOUT))
            release();
        if (sharing == null) return;
        if (sharing != link || !link.connected()) {
            stopSharing();
            return;
        }
        var channel = shareChannel;
        if (!link.access(channel).publish()) {
            stopSharing();
            return;
        }
        if (client.player != null && now - indicatorAt >= 1_000_000_000L) {
            client.player.displayClientMessage(ClientBridge.text("media_sharing_indicator"), true);
            indicatorAt = now;
        }
        if (!client.isWindowActive() || client.player == null || client.screen != null || client.getOverlay() != null
                || now - captureAt < 160_000_000L || !CAPTURING.compareAndSet(false, true)) return;
        long generation = shareGeneration;
        captureAt = now;
        try {
            Screenshot.takeScreenshot(client.getMainRenderTarget(), 1, image ->
                    Thread.startVirtualThread(() -> encode(link, channel, generation, image)));
        } catch (RuntimeException failure) {
            CAPTURING.set(false);
            stopSharing();
        }
    }

    private static void encode(MultimediaClientLink link, UUID channel, long generation, NativeImage image) {
        try (image) {
            if (generation != shareGeneration || sharing != link || !link.access(channel).publish()) return;
            double scale = Math.min(1, Math.min(640.0 / image.getWidth(), 360.0 / image.getHeight()));
            int w = Math.max(1, (int) (image.getWidth() * scale));
            int h = Math.max(1, (int) (image.getHeight() * scale));
            var frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    frame.setRGB(x, y, image.getPixel(x * image.getWidth() / w, y * image.getHeight() / h));
            var bytes = new ByteArrayOutputStream();
            try (var output = new MemoryCacheImageOutputStream(bytes)) {
                if (!ImageIO.write(frame, "JPEG", output)) return;
            }
            if (bytes.size() <= Format.JPEG.limit() && sharing == link && generation == shareGeneration)
                link.publish(channel, new Frame(Format.JPEG, SEQUENCE.getAndIncrement(), bytes.toByteArray()), false);
        } catch (IOException | RuntimeException ignored) {
        } finally {
            CAPTURING.set(false);
        }
    }

    static void viewing(boolean value) {
        viewing = value;
        if (!value) {
            PENDING.set(null);
            DECODED.set(null);
            release();
        }
    }

    static boolean canShare(MultimediaClientLink link) { return link != null && link.connected() && publisher(link) != null; }
    private static UUID publisher(MultimediaClientLink link) {
        var channels = link.channels().stream().filter(channel -> link.access(channel).publish()).limit(2).toList();
        return channels.size() == 1 ? channels.getFirst() : null;
    }
    static boolean sharing() { return sharing != null; }
    static void share(MultimediaClientLink link) {
        UUID channel = link == null ? null : publisher(link);
        if (channel != null && link.connected()) {
            shareChannel = channel;
            shareGeneration++;
            sharing = link;
        }
    }
    static void stopSharing() {
        var link = sharing;
        sharing = null;
        shareChannel = null;
        shareGeneration++;
        if (link != null) link.clearOutgoing();
    }

    static int videoWidth() { return visible == null ? 0 : visible.width(); }
    static int videoHeight() { return visible == null ? 0 : visible.height(); }

    static void reset() {
        stopSharing();
        viewing(false);
    }

    private static void release() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        visible = null;
        texture = null;
    }
}
