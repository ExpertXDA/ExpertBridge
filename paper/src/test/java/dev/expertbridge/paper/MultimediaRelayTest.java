package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Policy;
import dev.expertbridge.api.Multimedia.Routing;
import dev.expertbridge.core.MultimediaClientLink;
import dev.expertbridge.core.MultimediaControl;
import dev.expertbridge.core.MultimediaRelay;
import dev.expertbridge.core.MultimediaRouter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MultimediaRelayTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
    private static final UUID SENDER = UUID.randomUUID(), VIEWER = UUID.randomUUID(), OUTSIDER = UUID.randomUUID();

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
                 var sender = client(relay.offer(SENDER, 1, 0), new LinkedBlockingQueue<>());
                 var viewer = client(relay.offer(VIEWER, 1, 0), frames);
                 var outsider = client(relay.offer(OUTSIDER, 1, 0), uninvited)) {
                await(() -> sender.access(audio.id()).publish() && viewer.access(audio.id()).receive() && outsider.connected());
                assertFalse(outsider.publish(audio.id(), pcm(0), true));
                assertTrue(sender.publish(audio.id(), pcm(1), false));
                var delivered = frames.poll(4, TimeUnit.SECONDS);
                assertNotNull(delivered);
                assertEquals(SENDER, delivered.source());
                assertArrayEquals(pcm(1).payload(), delivered.frame().payload());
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
            var offer = videoLane.offer(VIEWER, 2, 0);
            var wrongPin = new MultimediaControl.Endpoint(2, Medium.VIDEO, videoLane.port(), new byte[32], offer.ticket());
            var rejected = new java.util.concurrent.CountDownLatch(1);
            try (var bad = new MultimediaClientLink(wrongPin, LOOPBACK, frames::offer, rejected::countDown)) {
                bad.start();
                assertTrue(rejected.await(5, TimeUnit.SECONDS));
                assertFalse(bad.connected());
            }
            try (var viewer = client(offer, frames)) {
                await(() -> viewer.access(video.id()).receive());
                long originalGrant = viewer.grantGeneration(video.id());
                var replayed = new java.util.concurrent.CountDownLatch(1);
                try (var replay = new MultimediaClientLink(offer, LOOPBACK, frames::offer, replayed::countDown)) {
                    replay.start();
                    assertTrue(replayed.await(5, TimeUnit.SECONDS));
                    assertFalse(replay.connected());
                }
                var bytes = new ByteArrayOutputStream();
                assertTrue(ImageIO.write(new BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB), "JPEG", bytes));
                assertTrue(source.publish(new Frame(Format.JPEG, 1, bytes.toByteArray())));
                var delivered = frames.poll(4, TimeUnit.SECONDS);
                assertNotNull(delivered);
                assertEquals(source.id(), delivered.source());
                assertArrayEquals(bytes.toByteArray(), delivered.frame().payload());
                assertEquals(0, audioLane.connected());
                video.access(VIEWER, Access.NONE);
                await(() -> viewer.grantGeneration(video.id()) == 0);
                video.access(VIEWER, new Access(false, true));
                await(() -> viewer.access(video.id()).receive());
                assertNotEquals(originalGrant, viewer.grantGeneration(video.id()));
            }
        }
    }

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
