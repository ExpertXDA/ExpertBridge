package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Format;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VideoCaptureTest {
    @Test
    void highDetailFrameFitsThePublicationBudgetAt720p() throws IOException {
        var image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        var random = new Random(4104);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, random.nextInt(148) * 0x010101);
            }
        }

        var settings = new VideoSettings.Profile(2560, 1440, 60, 2_250_000);
        byte[] jpeg = VideoCapture.jpeg(image, settings);
        var decoded = ImageIO.read(new ByteArrayInputStream(jpeg));

        assertEquals(30, VideoCapture.jpegFps(settings));
        assertTrue(jpeg.length <= settings.bytesPerSecond() / VideoCapture.jpegFps(settings));
        assertEquals(1280, decoded.getWidth());
        assertEquals(720, decoded.getHeight());
    }

    @Test
    void h264KeepsOneRecentFrameDuringAShortDecoderStall() {
        var first = new ClientVideoViews.Pending(Format.H264_IDR, new byte[0], 0, 1);
        var second = new ClientVideoViews.Pending(Format.H264_IDR, new byte[0], 16_000_000, 1);
        var third = new ClientVideoViews.Pending(Format.H264_IDR, new byte[0], 32_000_000, 1);
        var queued = ClientVideoViews.Waiting.add(ClientVideoViews.Waiting.add(null, first), second);

        assertSame(first, queued.next(25_000_000));
        assertSame(second, queued.next(40_000_000));
        queued = ClientVideoViews.Waiting.add(queued, third);
        assertSame(second, queued.next(36_000_000));
        assertSame(third, queued.latest());
    }

    @Test
    void jpegReplacesThePendingFrameEvenDuringABurst() {
        var first = new ClientVideoViews.Pending(Format.H264_IDR, new byte[0], 0, 1);
        var second = new ClientVideoViews.Pending(Format.JPEG, new byte[0], 16_000_000, 1);
        var queued = ClientVideoViews.Waiting.add(ClientVideoViews.Waiting.add(null, first), second);

        assertSame(second, queued.next(20_000_000));
    }

    @Test
    void thirtyFpsRemainsInOneRenderTierDuringShortDeliveryBursts() {
        var cadence = new ClientVideoViews.StreamCadence(0);
        for (int i = 1; i <= 30; i++) {
            long jitter = i % 2 == 0 ? 0 : 14_000_000;
            cadence.observe(i * 1_000_000_000L / 30 + jitter);
        }

        assertEquals(60, cadence.currentLimit(1_000_000_000L));
        assertEquals(0, cadence.currentLimit(1_350_000_000L));
    }

    @Test
    void sixtyFpsGetsEnoughRenderHeadroomWithoutRaisingTheIdleTier() {
        var cadence = new ClientVideoViews.StreamCadence(0);
        for (int i = 1; i <= 60; i++) cadence.observe(i * 1_000_000_000L / 60);
        assertEquals(120, cadence.currentLimit(1_000_000_000L));

        cadence.observe(2_000_000_000L);
        for (int i = 1; i <= 4; i++) cadence.observe(2_000_000_000L + i * 250_000_000L);
        assertEquals(15, cadence.currentLimit(3_000_000_000L));
    }
}
