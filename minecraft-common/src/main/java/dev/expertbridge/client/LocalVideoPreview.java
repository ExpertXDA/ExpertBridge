package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** One local preview frame. It has no reference to a network transport. */
final class LocalVideoPreview implements VideoCapture.Session, AutoCloseable {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("expertbridge", "capture_preview");
    private static final long TIMEOUT = 8_000_000_000L;
    private final long started = System.nanoTime();
    private final Thread worker;
    private volatile boolean active = true;
    private volatile boolean running = true;
    private volatile BufferedImage pending;
    private Process process;
    private int width;
    private int height;
    private boolean failed;

    LocalVideoPreview(VideoCapture.Source source) {
        worker = Thread.startVirtualThread(() -> {
            try { source.capture(this); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            catch (Exception | LinkageError unavailable) { }
            finally { running = false; }
        });
    }

    @Override public boolean active() { return active; }
    @Override public VideoCapture.Quality quality() { return VideoCapture.Quality.PREVIEW; }

    @Override public synchronized boolean attach(Process process) {
        if (!active) return false;
        this.process = process;
        return true;
    }

    @Override public void frame(BufferedImage image) {
        if (!active) return;
        double scale = Math.min(1, Math.min(320.0 / image.getWidth(), 180.0 / image.getHeight()));
        var copy = new BufferedImage(Math.max(1, (int) (image.getWidth() * scale)),
                Math.max(1, (int) (image.getHeight() * scale)), BufferedImage.TYPE_INT_RGB);
        var graphics = copy.createGraphics();
        try { graphics.drawImage(image, 0, 0, copy.getWidth(), copy.getHeight(), null); }
        finally { graphics.dispose(); }
        synchronized (this) {
            if (!active) return;
            pending = copy;
            active = false;
        }
    }

    void tick(Minecraft client) {
        var image = pending;
        if (image != null) {
            pending = null;
            width = image.getWidth();
            height = image.getHeight();
            var pixels = new NativeImage(width, height, false);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) pixels.setPixel(x, y, image.getRGB(x, y));
            }
            client.getTextureManager().register(TEXTURE, new DynamicTexture(() -> "ExpertBridge capture preview", pixels));
        }
        if (!failed && width == 0 && (!running || System.nanoTime() - started > TIMEOUT) && pending == null) {
            failed = true;
            stopWork();
        }
    }

    boolean running() { return running && !failed; }
    boolean failed() { return failed; }
    int width() { return width; }
    int height() { return height; }

    private synchronized void stopWork() {
        active = false;
        pending = null;
        if (process != null) process.destroyForcibly();
        worker.interrupt();
    }

    @Override public void close() {
        stopWork();
        if (width != 0) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        width = 0;
        height = 0;
    }
}
