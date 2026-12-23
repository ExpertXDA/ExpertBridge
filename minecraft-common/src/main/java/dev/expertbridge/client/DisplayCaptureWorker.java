package dev.expertbridge.client;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

/** Desktop capture entry point for a separate, non-headless JVM. It does not load Minecraft. */
public final class DisplayCaptureWorker {
    static final int MAX_DISPLAYS = 32;
    static final int MAX_WIDTH = 2560;
    static final int MAX_HEIGHT = 1440;

    private DisplayCaptureWorker() { }

    record Monitor(String id, Rectangle bounds, double scaleX, double scaleY) {
        static Monitor of(GraphicsDevice device) {
            var configuration = device.getDefaultConfiguration();
            var transform = configuration.getDefaultTransform();
            return new Monitor(device.getIDstring(), configuration.getBounds(), transform.getScaleX(),
                    transform.getScaleY());
        }

        static Monitor read(DataInputStream input) throws IOException {
            String id = input.readUTF();
            var bounds = new Rectangle(input.readInt(), input.readInt(), input.readInt(), input.readInt());
            double scaleX = input.readDouble(), scaleY = input.readDouble();
            if (id.isEmpty() || bounds.isEmpty() || !Double.isFinite(scaleX) || !Double.isFinite(scaleY)
                    || scaleX <= 0 || scaleY <= 0) throw new IOException("Invalid display description");
            return new Monitor(id, bounds, scaleX, scaleY);
        }

        void write(DataOutputStream output) throws IOException {
            output.writeUTF(id);
            output.writeInt(bounds.x);
            output.writeInt(bounds.y);
            output.writeInt(bounds.width);
            output.writeInt(bounds.height);
            output.writeDouble(scaleX);
            output.writeDouble(scaleY);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Expected list or capture");
        var environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
        try (var input = new DataInputStream(new BufferedInputStream(System.in));
             var output = new DataOutputStream(new BufferedOutputStream(System.out))) {
            switch (args[0]) {
                case "list" -> list(environment, output);
                case "capture" -> {
                    if (args.length != 2) throw new IllegalArgumentException("Expected capture port");
                    try (var socket = new Socket("127.0.0.1", Integer.parseInt(args[1]))) {
                        socket.setSendBufferSize(1 << 20);
                        socket.setTcpNoDelay(true);
                        capture(environment, input, new DataOutputStream(socket.getOutputStream()));
                    }
                }
                default -> throw new IllegalArgumentException("Expected list or capture");
            }
        }
    }

    private static void list(GraphicsEnvironment environment, DataOutputStream output) throws IOException {
        var devices = environment.getScreenDevices();
        int limit = Math.min(devices.length, MAX_DISPLAYS);
        output.writeInt(limit);
        for (int i = 0; i < limit; i++) Monitor.of(devices[i]).write(output);
    }

    private static void capture(GraphicsEnvironment environment, DataInputStream input, DataOutputStream output)
            throws Exception {
        var monitor = Monitor.read(input);
        var device = find(environment, monitor);
        var robot = new Robot(device);
        BufferedImage scaled = null;
        while (true) {
            int high = input.read();
            if (high == -1) return;
            int width = high << 8 | input.readUnsignedByte();
            int height = input.readUnsignedShort();
            if (width < 1 || width > MAX_WIDTH || height < 1 || height > MAX_HEIGHT)
                throw new IOException("Invalid frame dimensions");
            if (find(environment, monitor) != device) throw new IOException("The selected display changed");
            var bounds = monitor.bounds();
            var image = width > bounds.width || height > bounds.height
                    ? robot.createMultiResolutionScreenCapture(bounds).getResolutionVariant(width, height)
                    : robot.createScreenCapture(bounds);
            if (scaled == null || scaled.getWidth() != width || scaled.getHeight() != height)
                scaled = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
            var graphics = scaled.createGraphics();
            try { graphics.drawImage(image, 0, 0, width, height, null); }
            finally { graphics.dispose(); image.flush(); }
            output.write(((DataBufferByte) scaled.getRaster().getDataBuffer()).getData());
            output.flush();
        }
    }

    private static GraphicsDevice find(GraphicsEnvironment environment, Monitor monitor) throws IOException {
        for (var device : environment.getScreenDevices())
            if (Monitor.of(device).equals(monitor)) return device;
        throw new IOException("The selected display changed");
    }
}
