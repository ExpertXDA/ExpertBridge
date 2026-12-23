package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Policy;
import dev.expertbridge.api.Multimedia.Routing;
import dev.expertbridge.api.Multimedia.VideoInput;
import dev.expertbridge.core.H264AccessUnit;
import dev.expertbridge.core.MultimediaClientLink;
import dev.expertbridge.core.MultimediaControl;
import dev.expertbridge.core.MultimediaRelay;
import dev.expertbridge.core.MultimediaRouter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MultimediaRelayTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
    private static final UUID SENDER = UUID.randomUUID(), VIEWER = UUID.randomUUID(), OUTSIDER = UUID.randomUUID();
    // Baseline Annex B IDR for a 64x64 blue frame, including its SPS and PPS.
    private static final byte[] INDEPENDENT_IDR = Base64.getDecoder().decode(
            "AAAAAQkQAAAAAWdCwArcQmwEQAAAAwBAAAAFA8SJ4AAAAAFozg8sgAAAAWWIhAS8RigADMTHAAF9aOAAIkMnJyddddddddddddeA");

    @Test void unusedEndpointIsReofferedForAConnectionRetry() throws Exception {
        var cert = PaperMediaCertificate.generate();
        try (var router = new MultimediaRouter(medium -> {}, error -> fail(error));
             var relay = new MultimediaRelay(router, Medium.AUDIO, cert.context(), cert.fingerprint(),
                     new InetSocketAddress(LOOPBACK, 0))) {
            var first = relay.offer(SENDER, 1, 0, LOOPBACK);
            assertNotNull(first);
            assertNull(relay.offer(SENDER, 1, 0, LOOPBACK));
            MultimediaControl.Endpoint retry = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            while (retry == null && System.nanoTime() < deadline) {
                Thread.sleep(50);
                retry = relay.offer(SENDER, 1, 0, LOOPBACK);
            }
            assertNotNull(retry);
            assertArrayEquals(first.ticket(), retry.ticket());
            try (var connected = client(retry, new LinkedBlockingQueue<>())) {
                await(connected::connected);
                assertNull(relay.offer(SENDER, 1, 0, LOOPBACK));
            }
        }
    }

    @Test void audioPrivateRoomHonorsGrantConsentReplayAndRevocationOverTls() throws Exception {
        var frames = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var uninvited = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var raw = new LinkedBlockingQueue<Frame>();
        var cert = PaperMediaCertificate.generate();
        try (var router = new MultimediaRouter(medium -> {}, error -> fail(error));
             var owner = router.owner("Example");
             var audio = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
             var relay = new MultimediaRelay(router, Medium.AUDIO, cert.context(), cert.fingerprint(), new InetSocketAddress(LOOPBACK, 0))) {
            audio.access(SENDER, Access.BOTH);
            audio.access(VIEWER, Access.BOTH);
            try (var hook = audio.subscribe(incoming -> raw.offer(incoming.frame()));
                 var sender = client(relay.offer(SENDER, 1, 0, LOOPBACK), new LinkedBlockingQueue<>());
                 var viewer = client(relay.offer(VIEWER, 1, 0, LOOPBACK), frames);
                 var outsider = client(relay.offer(OUTSIDER, 1, 0, LOOPBACK), uninvited)) {
                await(() -> sender.access(audio.id()).publish() && viewer.access(audio.id()).receive() && outsider.connected());
                assertFalse(outsider.publish(audio.id(), pcm(0), true));
                assertTrue(sender.publish(audio.id(), pcm(1), false));
                var delivered = frames.poll(4, TimeUnit.SECONDS);
                assertNotNull(delivered);
                assertEquals(SENDER, delivered.source());
                assertArrayEquals(pcm(1).payload(), delivered.frame().payload());
                await(() -> sender.diagnostics().sentBytes() == 640);
                assertEquals(MultimediaClientLink.LinkState.CONNECTED, sender.diagnostics().state());
                assertEquals(640, viewer.diagnostics().receivedBytes());
                assertEquals(Format.PCM_16K_MONO, sender.diagnostics().sentFormat());
                assertEquals(Format.PCM_16K_MONO, viewer.diagnostics().receivedFormat());
                assertEquals(0, outsider.diagnostics().receivedBytes());
                assertNull(raw.poll(150, TimeUnit.MILLISECONDS));
                sender.shareMicrophone(audio.id());
                assertTrue(sender.publish(audio.id(), pcm(2), true));
                assertEquals(2, raw.poll(4, TimeUnit.SECONDS).sequence());
                assertEquals(2, frames.poll(4, TimeUnit.SECONDS).frame().sequence());
                assertNull(uninvited.poll(150, TimeUnit.MILLISECONDS));
                assertTrue(sender.publish(audio.id(), pcm(2), true));
                assertNull(frames.poll(250, TimeUnit.MILLISECONDS));
                long oldGrant = sender.grantGeneration(audio.id());
                audio.access(SENDER, Access.NONE);
                await(() -> !sender.access(audio.id()).publish());
                audio.access(SENDER, Access.BOTH);
                await(() -> sender.access(audio.id()).publish());
                assertFalse(sender.sharesMicrophone(audio.id()));
                assertFalse(sender.publish(audio.id(), oldGrant, pcm(3), true));
                assertTrue(sender.publish(audio.id(), pcm(3), true));
                assertEquals(3, frames.poll(4, TimeUnit.SECONDS).frame().sequence());
                assertNull(raw.poll(150, TimeUnit.MILLISECONDS));
                audio.access(VIEWER, Access.NONE);
                await(() -> !viewer.access(audio.id()).receive());
                assertTrue(sender.publish(audio.id(), pcm(4), false));
                assertNull(frames.poll(300, TimeUnit.MILLISECONDS));
                relay.revoke(SENDER);
                await(() -> !sender.connected());
            }
        }
    }

    @Test void videoUsesDistinctPortAndRejectsWrongPinAndReplayedTicket() throws Exception {
        var frames = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var cert = PaperMediaCertificate.generate();
        try (var router = new MultimediaRouter(medium -> {}, error -> fail(error));
             var owner = router.owner("Example");
             var video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
             var source = video.source();
             var audioLane = new MultimediaRelay(router, Medium.AUDIO, cert.context(), cert.fingerprint(), new InetSocketAddress(LOOPBACK, 0));
             var videoLane = new MultimediaRelay(router, Medium.VIDEO, cert.context(), cert.fingerprint(), new InetSocketAddress(LOOPBACK, 0))) {
            assertNotEquals(audioLane.port(), videoLane.port());
            video.access(VIEWER, new Access(false, true));
            var offer = videoLane.offer(VIEWER, 2, 0, LOOPBACK);
            var wrongPin = new MultimediaControl.Endpoint(2, Medium.VIDEO, videoLane.port(), new byte[32], offer.ticket());
            var rejected = new java.util.concurrent.CountDownLatch(1);
            try (var bad = new MultimediaClientLink(wrongPin, LOOPBACK, frames::offer, rejected::countDown)) {
                bad.start();
                assertTrue(rejected.await(5, TimeUnit.SECONDS));
                assertFalse(bad.connected());
                assertEquals(MultimediaClientLink.LinkState.TLS_FAILED, bad.diagnostics().state());
                assertEquals(0, bad.diagnostics().receivedBytes());
            }
            try (var viewer = client(offer, frames)) {
                await(() -> viewer.access(video.id()).receive());
                long originalGrant = viewer.grantGeneration(video.id());
                var replayed = new java.util.concurrent.CountDownLatch(1);
                try (var replay = new MultimediaClientLink(offer, LOOPBACK, frames::offer, replayed::countDown)) {
                    replay.start();
                    assertTrue(replayed.await(5, TimeUnit.SECONDS));
                    assertFalse(replay.connected());
                    assertEquals(MultimediaClientLink.LinkState.UNREACHABLE, replay.diagnostics().state());
                }
                var bytes = new ByteArrayOutputStream();
                assertTrue(ImageIO.write(new BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB), "JPEG", bytes));
                assertTrue(source.publish(new Frame(Format.JPEG, 1, bytes.toByteArray())));
                var delivered = frames.poll(4, TimeUnit.SECONDS);
                assertNotNull(delivered);
                assertEquals(source.id(), delivered.source());
                assertArrayEquals(bytes.toByteArray(), delivered.frame().payload());
                assertEquals(bytes.size(), viewer.diagnostics().receivedBytes());
                assertEquals(Format.JPEG, viewer.diagnostics().receivedFormat());
                assertEquals(0, audioLane.connected());
                video.access(VIEWER, Access.NONE);
                await(() -> viewer.grantGeneration(video.id()) == 0);
                video.access(VIEWER, new Access(false, true));
                await(() -> viewer.access(video.id()).receive());
                assertNotEquals(originalGrant, viewer.grantGeneration(video.id()));
            }
        }
    }

    @Test void videoPublisherExclusionRevokesOneViewerOverTls() throws Exception {
        var visible = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var other = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var revoked = new LinkedBlockingQueue<UUID>();
        var cert = PaperMediaCertificate.generate();
        var receive = new Access(false, true);
        try (var router = new MultimediaRouter(medium -> {}, error -> fail(error));
             var owner = router.owner("Example");
             var video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
             var slide = video.source();
             var relay = new MultimediaRelay(router, Medium.VIDEO, cert.context(), cert.fingerprint(),
                     new InetSocketAddress(LOOPBACK, 0))) {
            video.access(SENDER, new Access(true, false));
            video.access(VIEWER, receive);
            video.access(OUTSIDER, receive);
            try (var sender = client(relay.offer(SENDER, 3, 0, LOOPBACK), new LinkedBlockingQueue<>());
                 var viewer = new MultimediaClientLink(relay.offer(VIEWER, 3, 0, LOOPBACK), LOOPBACK, visible::offer, () -> {},
                         (channel, source) -> {
                             assertEquals(video.id(), channel);
                             revoked.add(source);
                         });
                 var legacy = client(relay.offer(OUTSIDER, 3, 0, LOOPBACK), other)) {
                viewer.start();
                await(() -> sender.access(video.id()).publish() && viewer.access(video.id()).receive()
                        && legacy.access(video.id()).receive());
                long viewerGrant = viewer.grantGeneration(video.id());
                long legacyGrant = legacy.grantGeneration(video.id());

                assertTrue(sender.publish(video.id(), jpeg(1), false));
                assertEquals(SENDER, visible.poll(4, TimeUnit.SECONDS).source());
                assertEquals(SENDER, other.poll(4, TimeUnit.SECONDS).source());

                video.access(VIEWER, receive, Set.of(SENDER));
                assertEquals(SENDER, revoked.poll(4, TimeUnit.SECONDS));
                assertEquals(viewerGrant, viewer.grantGeneration(video.id()));
                assertTrue(sender.publish(video.id(), jpeg(2), false));
                assertEquals(2, other.poll(4, TimeUnit.SECONDS).frame().sequence());
                assertEquals(legacyGrant, legacy.grantGeneration(video.id()));
                assertTrue(slide.publish(jpeg(1)));
                assertEquals(slide.id(), visible.poll(4, TimeUnit.SECONDS).source());
                assertEquals(slide.id(), other.poll(4, TimeUnit.SECONDS).source());

                video.access(OUTSIDER, receive, Set.of(SENDER));
                await(() -> legacy.access(video.id()).receive() && legacy.grantGeneration(video.id()) != legacyGrant);
                assertTrue(legacy.connected());
                video.access(VIEWER, receive, Set.of());
                assertTrue(sender.publish(video.id(), jpeg(3), false));
                assertEquals(3, visible.poll(4, TimeUnit.SECONDS).frame().sequence());
                assertNull(other.poll(150, TimeUnit.MILLISECONDS));
                assertNull(revoked.poll());
            }
        }
    }

    @Test void typedVideoGrantsAreIndependentAndSurviveOnlyWhileAuthorized() throws Exception {
        var received = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var revoked = new LinkedBlockingQueue<UUID>();
        var cert = PaperMediaCertificate.generate();
        try (var router = new MultimediaRouter(medium -> {}, error -> fail(error));
             var owner = router.owner("Example");
             var video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
             var relay = new MultimediaRelay(router, Medium.VIDEO, cert.context(), cert.fingerprint(),
                     new InetSocketAddress(LOOPBACK, 0))) {
            video.access(SENDER, Access.BOTH);
            video.access(OUTSIDER, Access.BOTH);
            video.access(VIEWER, new Access(false, true));
            var id = video.id();
            try (var sender = new MultimediaClientLink(relay.offer(SENDER, 4, 0, LOOPBACK), LOOPBACK, ignored -> {}, () -> {}, (channel, input) -> {});
                 var viewer = new MultimediaClientLink(relay.offer(VIEWER, 4, 0, LOOPBACK), LOOPBACK, received::offer, () -> {},
                         (channel, source) -> revoked.offer(source));
                 var legacy = client(relay.offer(OUTSIDER, 4, 0, LOOPBACK), new LinkedBlockingQueue<>())) {
                sender.start();
                viewer.start();
                await(() -> sender.access(id).publish() && viewer.access(id).receive() && legacy.access(id).publish());
                long camera = sender.videoGrantGeneration(id, VideoInput.CAMERA);
                long screen = sender.videoGrantGeneration(id, VideoInput.SCREEN);
                assertTrue(sender.publishVideo(id, camera, jpeg(1), VideoInput.CAMERA));
                assertEquals(1, received.poll(4, TimeUnit.SECONDS).frame().sequence());

                video.videoAccess(SENDER, Access.BOTH, Set.of(VideoInput.SCREEN), Set.of());
                video.videoAccess(OUTSIDER, Access.BOTH, Set.of(VideoInput.SCREEN), Set.of());
                await(() -> !sender.canPublishVideo(id, camera, VideoInput.CAMERA) && !legacy.access(id).publish());
                assertEquals(SENDER, revoked.poll(4, TimeUnit.SECONDS));
                assertEquals(OUTSIDER, revoked.poll(4, TimeUnit.SECONDS));
                assertTrue(legacy.access(id).receive());
                assertFalse(sender.publishVideo(id, camera, jpeg(2), VideoInput.CAMERA));
                assertFalse(sender.publishVideo(id, screen, jpeg(2), VideoInput.OTHER));
                assertTrue(sender.publishVideo(id, screen, jpeg(2), VideoInput.SCREEN));
                assertEquals(2, received.poll(4, TimeUnit.SECONDS).frame().sequence());

                video.videoAccess(SENDER, Access.BOTH, Set.of(VideoInput.values()), Set.of());
                await(() -> sender.videoGrantGeneration(id, VideoInput.CAMERA) != 0);
                assertEquals(screen, sender.videoGrantGeneration(id, VideoInput.SCREEN));
                assertFalse(sender.publishVideo(id, camera, jpeg(3), VideoInput.CAMERA));
                assertTrue(sender.publishVideo(id, sender.videoGrantGeneration(id, VideoInput.CAMERA), jpeg(3), VideoInput.CAMERA));
                assertEquals(3, received.poll(4, TimeUnit.SECONDS).frame().sequence());
            }
        }
    }

    @Test void switchesToJpegForLegacyViewersAndDecoderFallbackWithoutChangingCaptureGrants() throws Exception {
        byte[] unit = H264AccessUnit.pack(64, 64, INDEPENDENT_IDR);
        assertThrows(IllegalArgumentException.class, () -> H264AccessUnit.pack(128, 64, INDEPENDENT_IDR));
        var received = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var oldReceived = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var cert = PaperMediaCertificate.generate();
        try (var router = new MultimediaRouter(ignored -> {}, error -> fail(error));
             var owner = router.owner("Video");
             var video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
             var relay = new MultimediaRelay(router, Medium.VIDEO, cert.context(), cert.fingerprint(),
                     new InetSocketAddress(LOOPBACK, 0))) {
            var id = video.id();
            video.access(SENDER, new Access(true, false));
            video.access(VIEWER, new Access(false, true));
            video.access(OUTSIDER, new Access(false, true));
            try (var sender = new MultimediaClientLink(relay.offer(SENDER, 1, 0, LOOPBACK), LOOPBACK,
                         ignored -> {}, () -> {}, (channel, source) -> {}, true);
                 var viewer = new MultimediaClientLink(relay.offer(VIEWER, 1, 0, LOOPBACK), LOOPBACK,
                         received::offer, () -> {}, (channel, source) -> {}, true)) {
                sender.start();
                viewer.start();
                await(() -> sender.preferredVideoFormat(id) == Format.H264_IDR && viewer.access(id).receive());
                long screen = sender.videoGrantGeneration(id, VideoInput.SCREEN);
                assertTrue(sender.publishVideo(id, screen, new Frame(Format.H264_IDR, 1, unit), VideoInput.SCREEN));
                assertEquals(Format.H264_IDR, received.poll(4, TimeUnit.SECONDS).frame().format());

                try (var legacy = client(relay.offer(OUTSIDER, 1, 0, LOOPBACK), oldReceived)) {
                    await(() -> sender.preferredVideoFormat(id) == Format.JPEG && legacy.access(id).receive());
                    assertEquals(screen, sender.videoGrantGeneration(id, VideoInput.SCREEN));
                    assertFalse(sender.publishVideo(id, screen, new Frame(Format.H264_IDR, 2, unit), VideoInput.SCREEN));
                    assertTrue(sender.publishVideo(id, screen, jpeg(2), VideoInput.SCREEN));
                    assertEquals(Format.JPEG, oldReceived.poll(4, TimeUnit.SECONDS).frame().format());
                    assertEquals(Format.JPEG, received.poll(4, TimeUnit.SECONDS).frame().format());
                }

                await(() -> sender.preferredVideoFormat(id) == Format.H264_IDR);
                viewer.useJpegOnly();
                await(() -> sender.preferredVideoFormat(id) == Format.JPEG);
                assertEquals(screen, sender.videoGrantGeneration(id, VideoInput.SCREEN));
                assertTrue(sender.publishVideo(id, screen, jpeg(3), VideoInput.SCREEN));
                assertEquals(Format.JPEG, received.poll(4, TimeUnit.SECONDS).frame().format());
            }
        }
    }

    @Test void voiceFramesKeepTheirOrderWhileTheSameCallStreamsVideo() throws Exception {
        var received = new LinkedBlockingQueue<MultimediaClientLink.Output>();
        var videoFrames = new AtomicInteger();
        var videoSent = new AtomicInteger();
        var voiceSent = new AtomicInteger();
        var cert = PaperMediaCertificate.generate();
        byte[] slice = Arrays.copyOf(INDEPENDENT_IDR, 30_000);
        // Simulate the validation and transport cost of a large slice without invoking a decoder.
        Arrays.fill(slice, INDEPENDENT_IDR.length, slice.length, (byte) 0x55);
        byte[] unit = H264AccessUnit.pack(64, 64, slice);
        var address = new InetSocketAddress(LOOPBACK, 0);
        try (var router = new MultimediaRouter(ignored -> {}, error -> fail(error));
             var owner = router.owner("Call");
             var audio = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
             var video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
             var audioRelay = new MultimediaRelay(router, Medium.AUDIO, cert.context(), cert.fingerprint(), address);
             var videoRelay = new MultimediaRelay(router, Medium.VIDEO, cert.context(), cert.fingerprint(), address)) {
            for (var channel : java.util.List.of(audio, video)) {
                channel.access(SENDER, new Access(true, false));
                channel.access(VIEWER, new Access(false, true));
            }
            try (var mic = client(audioRelay.offer(SENDER, 1, 0, LOOPBACK), new LinkedBlockingQueue<>());
                 var ears = client(audioRelay.offer(VIEWER, 1, 0, LOOPBACK), received);
                 var capture = new MultimediaClientLink(videoRelay.offer(SENDER, 1, 0, LOOPBACK), LOOPBACK,
                         ignored -> {}, () -> {}, (channel, source) -> {}, true);
                 var screen = new MultimediaClientLink(videoRelay.offer(VIEWER, 1, 0, LOOPBACK), LOOPBACK,
                         frame -> videoFrames.incrementAndGet(), () -> {}, (channel, source) -> {}, true);
                 var clock = Executors.newScheduledThreadPool(2)) {
                capture.start();
                screen.start();
                await(() -> mic.access(audio.id()).publish() && ears.access(audio.id()).receive()
                        && capture.preferredVideoFormat(video.id()) == Format.H264_IDR && screen.access(video.id()).receive());
                long grant = capture.videoGrantGeneration(video.id(), VideoInput.SCREEN);
                var feed = clock.scheduleAtFixedRate(() -> {
                    int sequence = videoSent.incrementAndGet();
                    assertTrue(capture.publishVideo(video.id(), grant, new Frame(Format.H264_IDR, sequence, unit), VideoInput.SCREEN));
                }, 0, 16_666_667, TimeUnit.NANOSECONDS);
                var voice = clock.scheduleAtFixedRate(() -> {
                    int sequence = voiceSent.incrementAndGet();
                    if (sequence <= 50) assertTrue(mic.publish(audio.id(), pcm(sequence), false));
                }, 0, 20, TimeUnit.MILLISECONDS);
                try {
                    for (int sequence = 1; sequence <= 50; sequence++) {
                        var frame = received.poll(2, TimeUnit.SECONDS);
                        assertNotNull(frame, "Missing voice frame " + sequence);
                        assertEquals(sequence, frame.frame().sequence());
                    }
                    assertTrue(videoFrames.get() >= 40, "Too few video frames reached the call viewer");
                } finally {
                    feed.cancel(false);
                    voice.cancel(false);
                }
            }
        }
    }

    private static Frame jpeg(long sequence) { return new Frame(Format.JPEG, sequence, new byte[] {1}); }

    private static Frame pcm(long sequence) {
        var bytes = new byte[640];
        bytes[1] = (byte) sequence;
        return new Frame(Format.PCM_16K_MONO, sequence, bytes);
    }

    private static MultimediaClientLink client(MultimediaControl.Endpoint offer,
                                               LinkedBlockingQueue<MultimediaClientLink.Output> output) {
        assertNotNull(offer);
        var client = new MultimediaClientLink(offer, LOOPBACK, output::offer, () -> {});
        client.start();
        return client;
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long start = System.nanoTime();
        while (!condition.getAsBoolean() && System.nanoTime() - start < 5_000_000_000L) Thread.sleep(10);
        assertTrue(condition.getAsBoolean(), "Timed out waiting for multimedia state");
    }
}
