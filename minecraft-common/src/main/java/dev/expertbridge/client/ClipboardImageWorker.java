package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.AlphaComposite;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** One explicit paste in a desktop JVM. The only output is a fresh PNG, never clipboard text or paths. */
final class ClipboardImageWorker extends FilterOutputStream {
    private int remaining;

    private ClipboardImageWorker(OutputStream output, int limit) {
        super(output);
        remaining = limit;
    }

    public static void main(String[] args) throws IOException, UnsupportedFlavorException {
        int limit = new DataInputStream(System.in).readInt();
        if (limit < 1 || limit > MediaView.MAX_BYTES) throw new IOException("Invalid paste limit");
        writeImage(Toolkit.getDefaultToolkit().getSystemClipboard(), System.out, limit);
        System.out.flush();
        // AWT's event thread can outlive main after accessing the desktop.
        System.exit(0);
    }

    static void writeImage(Clipboard clipboard, OutputStream output, int limit)
            throws IOException, UnsupportedFlavorException {
        if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return;
        if (!(clipboard.getData(DataFlavor.imageFlavor) instanceof Image source))
            throw new IOException("Invalid clipboard image");
        int width = source.getWidth(null), height = source.getHeight(null);
        if (width < 1 || height < 1 || width > 4096 || height > 4096
                || (long) width * height > MediaView.MAX_PIXELS)
            throw new IOException("Clipboard image dimensions exceed limits");
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            if (!graphics.drawImage(source, 0, 0, null)) throw new IOException("Incomplete clipboard image");
        } finally {
            graphics.dispose();
        }
        try (var png = new MemoryCacheImageOutputStream(new ClipboardImageWorker(output, limit))) {
            if (!ImageIO.write(image, "png", png)) throw new IOException("No PNG writer");
        }
    }

    @Override public void write(int b) throws IOException {
        if (remaining == 0) throw new IOException("Clipboard image exceeds upload limit");
        remaining--;
        out.write(b);
    }

    @Override public void write(byte[] bytes, int offset, int length) throws IOException {
        if (length > remaining) throw new IOException("Clipboard image exceeds upload limit");
        remaining -= length;
        out.write(bytes, offset, length);
    }
}
