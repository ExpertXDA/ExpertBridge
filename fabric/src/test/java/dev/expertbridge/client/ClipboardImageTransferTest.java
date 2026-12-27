package dev.expertbridge.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ClipboardImageTransferTest {
    @TempDir Path temp;

    // A private, in-memory clipboard. No test invokes Toolkit.getSystemClipboard().
    public record SyntheticImage(BufferedImage image) implements Transferable {
        @Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{DataFlavor.imageFlavor}; }
        @Override public boolean isDataFlavorSupported(DataFlavor flavor) { return DataFlavor.imageFlavor.equals(flavor); }
        @Override public Object getTransferData(DataFlavor flavor) {
            if (!isDataFlavorSupported(flavor)) throw new IllegalArgumentException();
            return image;
        }

        public static void main(String[] args) throws Exception {
            int limit = new DataInputStream(System.in).readInt();
            switch (args[0]) {
                case "stall" -> Thread.sleep(30_000);
                case "overflow" -> System.out.write(new byte[limit + 1]);
                case "partial" -> { System.out.write(42); System.out.flush(); System.exit(1); }
                case "image" -> {
                    var image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
                    var random = new java.util.Random(123);
                    for (int y = 0; y < 300; y++)
                        for (int x = 0; x < 400; x++) image.setRGB(x, y, random.nextInt());
                    image.setRGB(1, 2, 0x8149aaee);
                    var clipboard = new Clipboard("fixture");
                    clipboard.setContents(new SyntheticImage(image), null);
                    ClipboardImageWorker.writeImage(clipboard, System.out, limit);
                }
                default -> throw new IllegalArgumentException();
            }
            System.out.flush();
        }
    }

    private Process child(String mode) throws Exception {
        Path tests = Path.of(SyntheticImage.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String paths = tests.toString();
        if (mode.equals("image")) {
            Path archive = temp.resolve("worker.jar");
            ClipboardImageTransfer.writeWorker(archive);
            paths = archive + File.pathSeparator + tests;
        }
        String executable = File.separatorChar == '\\' ? "java.exe" : "java";
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-Djava.awt.headless=true", "-cp", paths,
                SyntheticImage.class.getName(), mode).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }

    private static long deadline() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    }

    @Test void isolatedReaderReturnsOnlyAnImageAndPreservesAlpha() throws Exception {
        byte[] bytes = ClipboardImageTransfer.receive(child("image"), 1_000_000, deadline());
        assertTrue(bytes.length > 65_536);
        var image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertEquals(400, image.getWidth());
        assertEquals(300, image.getHeight());
        assertEquals(0x8149aaee, image.getRGB(1, 2));
    }

    @Test void ignoresTextAndEnforcesPixelDimensionAndLeaseLimits() throws Exception {
        var clipboard = new Clipboard("fixture");
        var bytes = new ByteArrayOutputStream();
        clipboard.setContents(new StringSelection("not an image"), null);
        ClipboardImageWorker.writeImage(clipboard, bytes, 1024);
        assertEquals(0, bytes.size());
        for (var image : new BufferedImage[]{
                new BufferedImage(4097, 1, BufferedImage.TYPE_BYTE_GRAY),
                new BufferedImage(2049, 2048, BufferedImage.TYPE_BYTE_GRAY)}) {
            clipboard.setContents(new SyntheticImage(image), null);
            assertThrows(IOException.class, () -> ClipboardImageWorker.writeImage(clipboard, bytes, 1_000_000));
            assertEquals(0, bytes.size());
        }
        clipboard.setContents(new SyntheticImage(new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_GRAY)), null);
        assertThrows(IOException.class, () -> ClipboardImageWorker.writeImage(clipboard, bytes, 32));
        assertTrue(bytes.size() <= 32);
    }

    @Test void rejectsOversizedOrIncompleteResponses() throws Exception {
        for (String mode : new String[]{"overflow", "partial"}) {
            var process = child(mode);
            assertThrows(IOException.class, () -> ClipboardImageTransfer.receive(process, 100, deadline()));
            assertTrue(process.waitFor(3, TimeUnit.SECONDS));
        }
    }

    @Test void timeoutAndCancellationStopThePendingChild() throws Exception {
        var expired = child("stall");
        assertThrows(IOException.class, () -> ClipboardImageTransfer.receive(expired, 100,
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(200)));
        assertTrue(expired.waitFor(3, TimeUnit.SECONDS));
        var cancelled = child("stall");
        var started = new CountDownLatch(1);
        var read = new FutureTask<>(() -> {
            started.countDown();
            return ClipboardImageTransfer.receive(cancelled, 100, deadline());
        });
        var thread = Thread.startVirtualThread(read);
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertTrue(read.cancel(true));
            assertTrue(thread.join(java.time.Duration.ofSeconds(3)));
            assertTrue(cancelled.waitFor(3, TimeUnit.SECONDS));
        } finally {
            cancelled.destroyForcibly();
        }
    }
}
