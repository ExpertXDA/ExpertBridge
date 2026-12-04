package dev.expertbridge.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

        VideoCapture.Quality quality = VideoCapture.Quality.HIGH;
        byte[] jpeg = VideoCapture.jpeg(image, quality);
        var decoded = ImageIO.read(new ByteArrayInputStream(jpeg));

        assertTrue(jpeg.length <= quality.bytesPerSecond / quality.fps);
        assertEquals(1280, decoded.getWidth());
        assertEquals(720, decoded.getHeight());
    }
}
