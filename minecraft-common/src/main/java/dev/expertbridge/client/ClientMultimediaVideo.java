package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.MultimediaClientLink;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** One on-demand video viewer and one locally enabled capture. */
final class ClientMultimediaVideo {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("expertbridge", "live_video");
    private static final long VIEW_TIMEOUT = 2_000_000_000L;
    private static final AtomicReference<Pending> PENDING = new AtomicReference<>();
    private static final AtomicReference<Picture> DECODED = new AtomicReference<>();
    private static final AtomicBoolean DECODING = new AtomicBoolean();
    private static final AtomicBoolean CAPTURING = new AtomicBoolean();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile boolean viewing;
    private static volatile Capture sharing;
    private static volatile boolean captureFailed;
    private static DynamicTexture texture;
    private static Picture visible;
    private static long captureAt;
    private static long indicatorAt;

    private record Pending(MultimediaClientLink link, MultimediaClientLink.Output output) { }
    private record Picture(MultimediaClientLink link, UUID channel, int width, int height, int[] pixels, long received) { }
    private static final class Capture implements VideoCapture.Session {
        final MultimediaClientLink link;
        final UUID channel;
        final VideoCapture.Source source;
        final VideoCapture.Quality quality;
        volatile long lastFrame = System.nanoTime();
        Thread worker;
        Process process;
        long budgetStart;
        int bytes;

        Capture(MultimediaClientLink link, UUID channel, VideoCapture.Source source, VideoCapture.Quality quality) {
            this.link = link;
            this.channel = channel;
            this.source = source;
            this.quality = quality;
        }

        @Override public boolean active() {
            return sharing == this && link.connected() && link.access(channel).publish();
        }

        @Override public boolean attach(Process process) {
            synchronized (ClientMultimediaVideo.class) {
                if (!active()) return false;
                this.process = process;
                return true;
            }
        }

        @Override public void frame(BufferedImage image) {
            if (!active()) return;
            try {
                lastFrame = System.nanoTime();
                byte[] encoded = VideoCapture.jpeg(image, quality, 0.72f);
                if (encoded.length > Format.JPEG.limit()) encoded = VideoCapture.jpeg(image, quality, 0.48f);
                if (encoded.length > Format.JPEG.limit()) return;
                synchronized (ClientMultimediaVideo.class) {
                    if (!active()) return;
                    long now = System.nanoTime();
                    if (now - budgetStart >= 1_000_000_000L) {
                        budgetStart = now;
                        bytes = 0;
                    }
                    if (bytes + encoded.length > quality.bytesPerSecond) return;
                    if (link.publish(channel, new Frame(Format.JPEG, SEQUENCE.getAndIncrement(), encoded), false))
                        bytes += encoded.length;
                }
            } catch (IOException | RuntimeException failure) {
                end(this, true);
            }
        }

        void run() {
            try {
                source.capture(quality, this);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception | LinkageError failure) {
                end(this, true);
            } finally {
                end(this, false);
            }
        }
    }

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
        var capture = sharing;
        if (capture == null) return;
        if (capture.link != link || !capture.active()) {
            end(capture, false);
            return;
        }
        if (client.player != null && now - indicatorAt >= 1_000_000_000L) {
            client.player.displayClientMessage(ClientBridge.text("media_sharing_indicator"), true);
            indicatorAt = now;
        }
        if (capture.source != VideoCapture.GAME) {
            if (now - capture.lastFrame >= 8_000_000_000L) end(capture, true);
            return;
        }
        if (!client.isWindowActive() || client.player == null || client.screen != null || client.getOverlay() != null
                || now - captureAt < 1_000_000_000L / capture.quality.fps || !CAPTURING.compareAndSet(false, true)) return;
        captureAt = now;
        try {
            Screenshot.takeScreenshot(client.getMainRenderTarget(), 1, image ->
                    Thread.startVirtualThread(() -> encode(capture, image)));
        } catch (RuntimeException failure) {
            CAPTURING.set(false);
            end(capture, true);
        }
    }

    private static void encode(Capture capture, NativeImage image) {
        try (image) {
            if (!capture.active()) return;
            double scale = Math.min(1, Math.min(capture.quality.width / (double) image.getWidth(),
                    capture.quality.height / (double) image.getHeight()));
            int width = Math.max(1, (int) (image.getWidth() * scale));
            int height = Math.max(1, (int) (image.getHeight() * scale));
            var frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++)
                    frame.setRGB(x, y, image.getPixel(x * image.getWidth() / width, y * image.getHeight() / height));
            capture.frame(frame);
        } catch (RuntimeException failure) {
            end(capture, true);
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

    static boolean canShare(MultimediaClientLink link) { return !publishers(link).isEmpty(); }

    static List<UUID> publishers(MultimediaClientLink link) {
        if (link == null || !link.connected()) return List.of();
        return link.channels().stream().filter(channel -> link.access(channel).publish()).sorted().toList();
    }

    static boolean sharing() { return sharing != null; }
    static boolean captureFailed() { return captureFailed; }

    static synchronized boolean share(MultimediaClientLink link, UUID channel, VideoCapture.Source source,
                                      VideoCapture.Quality quality) {
        if (sharing != null || link == null || channel == null || !link.connected() || !link.access(channel).publish())
            return false;
        var capture = new Capture(link, channel, source, quality);
        captureFailed = false;
        sharing = capture;
        if (source != VideoCapture.GAME) capture.worker = Thread.startVirtualThread(capture::run);
        return true;
    }

    static void stopSharing() { end(sharing, false); }

    private static synchronized void end(Capture capture, boolean failure) {
        if (capture == null || sharing != capture) return;
        sharing = null;
        captureFailed = failure;
        capture.link.clearOutgoing();
        if (capture.process != null) capture.process.destroyForcibly();
        if (capture.worker != null && capture.worker != Thread.currentThread()) capture.worker.interrupt();
    }

    static int videoWidth() { return visible == null ? 0 : visible.width(); }
    static int videoHeight() { return visible == null ? 0 : visible.height(); }

    static void reset() {
        stopSharing();
        captureFailed = false;
        viewing(false);
    }

    private static void release() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        visible = null;
        texture = null;
    }
}
