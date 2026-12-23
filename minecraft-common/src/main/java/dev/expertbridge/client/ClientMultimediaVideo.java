package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.MultimediaClientLink;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** Video reception and one explicitly enabled local capture. */
public final class ClientMultimediaVideo {
    static final ClientVideoViews VIEWS = new ClientVideoViews();
    private static final AtomicBoolean CAPTURING = new AtomicBoolean();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile Capture sharing;
    private static volatile boolean captureFailed;
    private static long indicatorAt;
    private static final long LOWER_AFTER = TimeUnit.MILLISECONDS.toNanos(750);
    private static final long RAISE_AFTER = TimeUnit.SECONDS.toNanos(5);

    record QualityStatus(VideoCapture.Quality requested, VideoCapture.Quality effective) { }

    private static final class Capture implements VideoCapture.Session {
        final MultimediaClientLink link;
        final UUID channel;
        final long grant;
        final VideoCapture.Source source;
        volatile QualityStatus profile;
        volatile long lastFrame = System.nanoTime();
        final VideoCapture.Cadence cadence = new VideoCapture.Cadence();
        final VideoCapture.Cadence jpegCadence = new VideoCapture.Cadence();
        Thread worker;
        Process process;
        private BufferedImage gameImage;
        private LiveVideoCodec encoder;
        private VideoCapture.Quality encoderQuality;
        private boolean hardwareEncoder = true;
        private boolean encoderFailed;
        private Format lastFormat;
        private long budgetAt;
        private double availableBytes;
        long pressureSince;
        long clearSince;

        Capture(MultimediaClientLink link, UUID channel, VideoCapture.Source source, VideoCapture.Quality quality) {
            this.link = link;
            this.channel = channel;
            this.grant = link.videoGrantGeneration(channel, source.input());
            this.source = source;
            this.profile = new QualityStatus(quality, quality);
        }

        @Override public boolean active() {
            return sharing == this && link.canPublishVideo(channel, grant, source.input());
        }

        @Override public VideoCapture.Quality quality() { return profile.effective(); }

        @Override public boolean attach(Process process) {
            synchronized (ClientMultimediaVideo.class) {
                if (!active()) return false;
                this.process = process;
                return true;
            }
        }

        @Override public void frame(BufferedImage image) {
            frame(image, quality());
        }

        @Override public boolean acceptsEncodedVideo() {
            return active() && link.preferredVideoFormat(channel) == Format.H264_IDR;
        }

        @Override public void encodedFrame(byte[] frame, VideoCapture.Quality attempted) {
            VideoPipelineMetrics.captured();
            if (prepareFrame(attempted)) publish(frame, Format.H264_IDR, attempted);
        }

        private void frame(BufferedImage image, VideoCapture.Quality attempted) {
            if (!prepareFrame(attempted)) return;
            try {
                byte[] encoded = encodeH264(image, attempted);
                var format = encoded == null ? Format.JPEG : Format.H264_IDR;
                if (encoded == null) {
                    var settings = attempted.settings();
                    if (!jpegCadence.due(System.nanoTime(), VideoCapture.jpegFps(settings))) return;
                    encoded = VideoCapture.jpeg(image, settings);
                }
                VideoPipelineMetrics.captured();
                publish(encoded, format, attempted);
            } catch (IOException | RuntimeException failure) {
                end(this, true);
            }
        }

        private boolean prepareFrame(VideoCapture.Quality attempted) {
            synchronized (ClientMultimediaVideo.class) {
                if (!active() || attempted != quality()) return false;
                long now = System.nanoTime();
                lastFrame = now;
                adapt(now, link.videoBacklogged(now));
                return attempted == quality();
            }
        }

        private void publish(byte[] encoded, Format format, VideoCapture.Quality attempted) {
            if (encoded.length > format.limit()) {
                VideoPipelineMetrics.oversized();
                return;
            }
            synchronized (ClientMultimediaVideo.class) {
                if (!active() || attempted != quality()) return;
                long now = System.nanoTime();
                int bitrateBudget = attempted.settings().bytesPerSecond();
                // Keep one bounded burst of credit across second boundaries and debit accepted frames only.
                int burst = Math.max(format.limit(), bitrateBudget / 12);
                availableBytes = budgetAt == 0 ? burst
                        : Math.min(burst, availableBytes + (now - budgetAt) * (bitrateBudget / 1_000_000_000.0));
                budgetAt = now;
                if (encoded.length > availableBytes) {
                    VideoPipelineMetrics.rateLimited();
                    return;
                }
                if (link.publishVideo(channel, grant, new Frame(format, SEQUENCE.getAndIncrement(), encoded), source.input())) {
                    VideoPipelineMetrics.queued();
                    availableBytes -= encoded.length;
                    if (lastFormat != format) {
                        LiveVideoCodec.report(format == Format.JPEG ? "Publishing JPEG" :
                                hardwareEncoder ? "Publishing H.264 with NVENC" : "Publishing H.264 in software");
                        lastFormat = format;
                    }
                }
            }
        }

        private byte[] encodeH264(BufferedImage image, VideoCapture.Quality attempted) {
            var size = LiveVideoCodec.captureSize(image, attempted);
            LiveVideoCodec current;
            synchronized (ClientMultimediaVideo.class) {
                if (!active() || encoderFailed || link.preferredVideoFormat(channel) != Format.H264_IDR
                        || size.width() < 64 || size.height() < 32) {
                    closeEncoder();
                    return null;
                }
                if (encoder != null && (encoderQuality != attempted || !encoder.size().equals(size))) closeEncoder();
                current = encoder;
            }
            while (true) {
                try {
                    if (current == null) {
                        current = LiveVideoCodec.encoder(size, attempted, hardwareEncoder);
                        synchronized (ClientMultimediaVideo.class) {
                            if (!active() || quality() != attempted) {
                                current.close();
                                return null;
                            }
                            encoder = current;
                            encoderQuality = attempted;
                        }
                    }
                    return current.encode(image);
                } catch (IOException | RuntimeException unavailable) {
                    synchronized (ClientMultimediaVideo.class) {
                        if (!active() || quality() != attempted) return null;
                        closeEncoder();
                        if (!hardwareEncoder) {
                            encoderFailed = true;
                            return null;
                        }
                        hardwareEncoder = false;
                        current = null;
                    }
                }
            }
        }

        private void closeEncoder() {
            if (encoder != null) {
                encoder.close();
                encoder = null;
            }
        }

        private void adapt(long now, boolean backlogged) {
            var current = profile;
            if (backlogged) {
                clearSince = 0;
                if (pressureSince == 0) pressureSince = now;
                if (now - pressureSince >= LOWER_AFTER && quality() != VideoCapture.Quality.LOW) {
                    adaptProfile(current, current.effective().lower(), "send backlog");
                    pressureSince = now;
                }
            } else {
                pressureSince = 0;
                if (clearSince == 0) clearSince = now;
                if (now - clearSince >= RAISE_AFTER && current.effective() != current.requested()) {
                    adaptProfile(current, current.effective().higher(), "send queue recovered");
                    clearSince = now;
                }
            }
        }

        private void adaptProfile(QualityStatus current, VideoCapture.Quality effective, String reason) {
            if (VideoPipelineMetrics.enabled())
                LiveVideoCodec.report("Screen share quality " + current.effective() + " -> " + effective + " (" + reason + ")");
            setProfile(new QualityStatus(current.requested(), effective));
        }

        private void setProfile(QualityStatus next) {
            profile = next;
            closeEncoder();
            link.clearOutgoing();
        }

        void run() {
            try {
                source.capture(this);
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
        VIEWS.offer(link, output);
    }

    static void tick(Minecraft client, MultimediaClientLink link) {
        VIEWS.tick(client, link);
        VideoPipelineMetrics.tick(link);
        long now = System.nanoTime();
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
        if (capture.source != VideoCapture.GAME && now - capture.lastFrame >= 8_000_000_000L) end(capture, true);
    }

    public static void present(Minecraft client) {
        VIEWS.present(client);
    }

    public static int videoRenderLimit() {
        return VIEWS.videoRenderLimit();
    }

    public static void captureGame(Minecraft client) {
        var capture = sharing;
        if (capture == null || capture.source != VideoCapture.GAME || !capture.active()) return;
        var profile = capture.quality();
        if (!client.isWindowActive() || client.player == null || client.screen != null || client.getOverlay() != null
                || CAPTURING.get() || !capture.cadence.due(System.nanoTime(), profile.settings().fps())
                || !CAPTURING.compareAndSet(false, true)) return;
        try {
            Screenshot.takeScreenshot(client.getMainRenderTarget(), 1, image ->
                    Thread.startVirtualThread(() -> encode(capture, profile, image)));
        } catch (RuntimeException failure) {
            CAPTURING.set(false);
            end(capture, true);
        }
    }

    private static void encode(Capture capture, VideoCapture.Quality profile, NativeImage image) {
        try (image) {
            if (!capture.active() || capture.quality() != profile) return;
            var settings = profile.settings();
            double scale = Math.min(1, Math.min(settings.width() / (double) image.getWidth(),
                    settings.height() / (double) image.getHeight()));
            int width = Math.max(1, (int) (image.getWidth() * scale));
            int height = Math.max(1, (int) (image.getHeight() * scale));
            var frame = capture.gameImage;
            if (frame == null || frame.getWidth() != width || frame.getHeight() != height)
                capture.gameImage = frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var data = ((DataBufferInt) frame.getRaster().getDataBuffer()).getData();
            if (width == image.getWidth() && height == image.getHeight()) {
                var pixels = org.lwjgl.system.MemoryUtil.memIntBuffer(image.getPointer(), data.length);
                for (int i = 0; i < data.length; i++) {
                    int abgr = pixels.get(i);
                    data[i] = (abgr & 255) << 16 | abgr & 0xff00 | (abgr >>> 16) & 255;
                }
            } else {
                for (int y = 0; y < height; y++)
                    for (int x = 0; x < width; x++)
                        data[y * width + x] = image.getPixel(x * image.getWidth() / width, y * image.getHeight() / height);
            }
            capture.frame(frame, profile);
        } catch (RuntimeException failure) {
            end(capture, true);
        } finally {
            CAPTURING.set(false);
        }
    }

    static boolean canShare(MultimediaClientLink link) { return !publishers(link).isEmpty(); }

    static List<UUID> publishers(MultimediaClientLink link) {
        if (link == null || !link.connected()) return List.of();
        return link.channels().stream().filter(channel -> link.access(channel).publish()).sorted().toList();
    }

    static boolean sharing() { return sharing != null; }

    static boolean sharing(UUID channel) {
        var current = sharing;
        return current != null && current.channel.equals(channel);
    }
    static boolean captureFailed() { return captureFailed; }

    static QualityStatus sharingQuality() {
        var capture = sharing;
        return capture == null ? null : capture.profile;
    }

    static synchronized void cycleQuality() {
        var capture = sharing;
        if (capture == null || !capture.active()) return;
        var next = capture.profile.requested() == VideoCapture.Quality.STANDARD
                ? VideoCapture.Quality.HIGH : VideoCapture.Quality.STANDARD;
        capture.setProfile(new QualityStatus(next, next));
        capture.pressureSince = capture.clearSince = 0;
    }

    static synchronized boolean share(MultimediaClientLink link, UUID channel, VideoCapture.Source source,
                                      VideoCapture.Quality quality) {
        if (sharing != null || link == null || channel == null) return false;
        var capture = new Capture(link, channel, source, quality);
        if (!link.canPublishVideo(channel, capture.grant, source.input())) return false;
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
        capture.closeEncoder();
        if (capture.process != null) capture.process.destroyForcibly();
        if (capture.worker != null && capture.worker != Thread.currentThread()) capture.worker.interrupt();
    }

    static void reset() {
        stopSharing();
        captureFailed = false;
        VideoPipelineMetrics.reset();
        VIEWS.reset();
        ClientWorldVideoScreens.reset();
    }
}
