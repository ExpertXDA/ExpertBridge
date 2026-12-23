package dev.expertbridge.client;

import dev.expertbridge.core.MultimediaClientLink;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.LoggerFactory;

/** Counts frames at the pipeline boundaries without logging individual frames. */
final class VideoPipelineMetrics {
    private static final boolean ENABLED = Boolean.getBoolean("expertbridge.video.metrics");
    private static final long INTERVAL = TimeUnit.SECONDS.toNanos(1);
    private static final AtomicInteger CAPTURED = new AtomicInteger();
    private static final AtomicInteger QUEUED = new AtomicInteger();
    private static final AtomicInteger RECEIVED = new AtomicInteger();
    private static final AtomicInteger ADMITTED = new AtomicInteger();
    private static final AtomicInteger DECODED = new AtomicInteger();
    private static final AtomicInteger PRESENTED = new AtomicInteger();
    private static final AtomicInteger RATE_LIMITED = new AtomicInteger();
    private static final AtomicInteger OVERSIZED = new AtomicInteger();
    private static MultimediaClientLink previousLink;
    private static long previousSent;
    private static long sampledAt;

    private VideoPipelineMetrics() { }

    static boolean enabled() { return ENABLED; }

    static void captured() { if (ENABLED) CAPTURED.incrementAndGet(); }
    static void queued() { if (ENABLED) QUEUED.incrementAndGet(); }
    static void received() { if (ENABLED) RECEIVED.incrementAndGet(); }
    static void admitted() { if (ENABLED) ADMITTED.incrementAndGet(); }
    static void decoded() { if (ENABLED) DECODED.incrementAndGet(); }
    static void presented() { if (ENABLED) PRESENTED.incrementAndGet(); }
    static void rateLimited() { if (ENABLED) RATE_LIMITED.incrementAndGet(); }
    static void oversized() { if (ENABLED) OVERSIZED.incrementAndGet(); }

    static void tick(MultimediaClientLink link) {
        if (!ENABLED) return;
        long now = System.nanoTime();
        if (sampledAt == 0) sampledAt = now;
        long interval = now - sampledAt;
        if (interval < INTERVAL) return;
        sampledAt = now;
        long totalSent = link == null ? 0 : link.videoSentFrames();
        long sent = link == previousLink ? totalSent - previousSent : totalSent;
        previousLink = link;
        previousSent = totalSent;
        int captured = CAPTURED.getAndSet(0);
        int queued = QUEUED.getAndSet(0);
        int received = RECEIVED.getAndSet(0);
        int admitted = ADMITTED.getAndSet(0);
        int decoded = DECODED.getAndSet(0);
        int presented = PRESENTED.getAndSet(0);
        int rateLimited = RATE_LIMITED.getAndSet(0);
        int oversized = OVERSIZED.getAndSet(0);
        if (captured + queued + sent + received + admitted + decoded + presented != 0) {
            LoggerFactory.getLogger("ExpertBridge/Video").info(
                    "Video frames in {} ms: captured={} queued={} sent={} received={} admitted={} decoded={} presented={} rateLimited={} oversized={}",
                    TimeUnit.NANOSECONDS.toMillis(interval), captured, queued, sent, received, admitted, decoded, presented,
                    rateLimited, oversized);
        }
    }

    static void reset() {
        if (!ENABLED) return;
        previousLink = null;
        previousSent = sampledAt = 0;
        CAPTURED.set(0);
        QUEUED.set(0);
        RECEIVED.set(0);
        ADMITTED.set(0);
        DECODED.set(0);
        PRESENTED.set(0);
        RATE_LIMITED.set(0);
        OVERSIZED.set(0);
    }
}
