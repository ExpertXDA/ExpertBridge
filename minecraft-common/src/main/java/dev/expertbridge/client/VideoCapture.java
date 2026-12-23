package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.VideoInput;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import net.minecraft.network.chat.Component;

/** Local-only discovery and video capture. Opening the picker never opens a device for streaming. */
final class VideoCapture {
    enum Quality {
        LOW, STANDARD, HIGH, PREVIEW;

        VideoSettings.Profile settings() { return VideoSettings.profile(this); }

        Quality lower() {
            return switch (this) {
                case HIGH -> STANDARD;
                case STANDARD, LOW, PREVIEW -> LOW;
            };
        }

        Quality higher() {
            return this == LOW ? STANDARD : HIGH;
        }
    }

    interface Session {
        boolean active();
        Quality quality();
        boolean attach(Process process);
        void frame(BufferedImage image);
        default boolean acceptsEncodedVideo() { return false; }
        default void encodedFrame(byte[] frame, Quality quality) { throw new IllegalStateException("Local preview"); }
    }

    record CaptureMode(Quality quality, boolean encoded) {
        static CaptureMode current(Session session) {
            return new CaptureMode(session.quality(), session.acceptsEncodedVideo());
        }

        boolean active(Session session) {
            return session.active() && session.quality() == quality && session.acceptsEncodedVideo() == encoded;
        }

        int fps() {
            return encoded ? quality.settings().fps() : jpegFps(quality.settings());
        }
    }

    interface Source {
        VideoInput input();
        Component label();
        void capture(Session session) throws Exception;
    }

    /** Keeps at most one waiting frame so capture can run while the previous frame is encoding. */
    static final class FrameQueue implements AutoCloseable {
        private record Frame(BufferedImage image, Quality quality) { }
        private final Session session;
        private final Thread worker;
        private Frame pending;
        private BufferedImage spare;
        private boolean closed;

        FrameQueue(Session session) {
            this.session = session;
            worker = Thread.startVirtualThread(this::publish);
        }

        BufferedImage image(int width, int height, int type) {
            BufferedImage image;
            synchronized (this) {
                image = spare;
                spare = null;
                if (image == null && pending != null) {
                    image = pending.image();
                    pending = null;
                }
            }
            if (image == null || image.getWidth() != width || image.getHeight() != height || image.getType() != type)
                return new BufferedImage(width, height, type);
            return image;
        }

        synchronized void offer(BufferedImage image, Quality quality) {
            if (!closed) {
                if (pending != null && spare == null) spare = pending.image();
                pending = new Frame(image, quality);
                notifyAll();
            }
        }

        private void publish() {
            try {
                while (session.active()) {
                    Frame frame;
                    synchronized (this) {
                        while (pending == null && !closed) wait();
                        if (closed) return;
                        frame = pending;
                        pending = null;
                    }
                    if (session.active() && session.quality() == frame.quality()) session.frame(frame.image());
                    synchronized (this) {
                        if (!closed) spare = frame.image();
                    }
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }

        @Override public synchronized void close() {
            closed = true;
            pending = null;
            spare = null;
            worker.interrupt();
        }
    }

    static final Source GAME = new Source() {
        @Override public VideoInput input() { return VideoInput.SCREEN; }
        @Override public Component label() { return ClientBridge.text("media_source_game"); }
        @Override public void capture(Session session) {
            throw new IllegalStateException("Minecraft's framebuffer is captured on the render thread");
        }
    };

    private static final Pattern CAMERA = Pattern.compile("^\\[[^]]+] \"([^\"]+)\" \\(video(?:, audio)?\\)$");
    private static final Pattern DEVICE_ID = Pattern.compile("^\\[[^]]+]\\s+Alternative name \"(@device_[^\"]+)\"$");
    private static final float[] JPEG_QUALITIES = { 0.72f, 0.48f, 0.24f, 0.10f, 0f };
    private static final int CAMERA_LIST_LIMIT = 64 * 1024;
    private static Path displayWorkerJar;
    private VideoCapture() { }

    static List<Source> sources() {
        var sources = new ArrayList<Source>();
        sources.add(GAME);
        try { sources.addAll(displays()); }
        catch (IOException | RuntimeException | LinkageError unavailable) {
            // Game framebuffer and application-window capture remain available.
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        if (com.sun.jna.Platform.isWindows()) {
            try { sources.addAll(WindowsVideoWindow.sources()); }
            catch (RuntimeException | LinkageError ignored) { }
            Path ffmpeg = ffmpeg();
            if (ffmpeg != null) {
                try { sources.addAll(cameras(ffmpeg)); }
                catch (IOException ignored) { }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
        }
        return List.copyOf(sources);
    }

    static int jpegFps(VideoSettings.Profile settings) {
        return Math.min(30, settings.fps());
    }

    static byte[] jpeg(BufferedImage original, VideoSettings.Profile settings) throws IOException {
        int targetBytes = Math.min(Format.JPEG.limit(), settings.bytesPerSecond() / jpegFps(settings));
        double scale = Math.min(1, Math.min(Math.min(1280, settings.width()) / (double) original.getWidth(),
                Math.min(720, settings.height()) / (double) original.getHeight()));
        BufferedImage image = original;
        if (scale < 1 || original.getColorModel().hasAlpha()) {
            int width = Math.max(1, (int) (original.getWidth() * scale));
            int height = Math.max(1, (int) (original.getHeight() * scale));
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try { graphics.drawImage(original, 0, 0, width, height, null); }
            finally { graphics.dispose(); }
        }
        var writer = ImageIO.getImageWritersByFormatName("JPEG").next();
        var bytes = new ByteArrayOutputStream();
        var frame = new IIOImage(image, null, null);
        try {
            var options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            for (float compression : JPEG_QUALITIES) {
                bytes.reset();
                try (var output = new MemoryCacheImageOutputStream(bytes)) {
                    writer.setOutput(output);
                    options.setCompressionQuality(compression);
                    writer.write(null, frame, options);
                }
                if (bytes.size() <= targetBytes) break;
            }
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    static final class Cadence {
        private long deadline;
        private long interval;

        boolean due(long now, int fps) {
            long period = TimeUnit.SECONDS.toNanos(1) / fps;
            if (period == interval && now < deadline) return false;
            deadline = period == interval ? Math.max(deadline + period, now) : now + period;
            interval = period;
            return true;
        }

        void await(int fps) throws InterruptedException {
            while (!due(System.nanoTime(), fps)) {
                long remaining = deadline - System.nanoTime();
                if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            }
        }
    }

    private static Process displayWorker(String... arguments) throws IOException {
        // Minecraft sets java.awt.headless=true in Main. Only this helper needs a desktop toolkit.
        String executable = com.sun.jna.Platform.isWindows() ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", executable);
        var command = new ArrayList<>(List.of(java.toString(), "-Djava.awt.headless=false", "-Xmx256m",
                "-XX:ActiveProcessorCount=2", "-cp", displayWorkerClasspath().toString(),
                DisplayCaptureWorker.class.getName()));
        command.addAll(List.of(arguments));
        return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    private static synchronized Path displayWorkerClasspath() throws IOException {
        if (displayWorkerJar != null) return displayWorkerJar;
        // A child JVM cannot use the virtual class paths exposed by mod loaders.
        Path archive = Files.createTempFile("expertbridge-display-", ".jar");
        try {
            try (var jar = new JarOutputStream(Files.newOutputStream(archive))) {
                for (Class<?> type : List.of(DisplayCaptureWorker.class, DisplayCaptureWorker.Monitor.class)) {
                    String resource = type.getName().replace('.', '/') + ".class";
                    try (var bytes = type.getResourceAsStream("/" + resource)) {
                        if (bytes == null) throw new IOException("Missing display capture helper class " + resource);
                        jar.putNextEntry(new JarEntry(resource));
                        bytes.transferTo(jar);
                        jar.closeEntry();
                    }
                }
            }
            archive.toFile().deleteOnExit();
            displayWorkerJar = archive;
            return archive;
        } catch (IOException | RuntimeException error) {
            try { Files.deleteIfExists(archive); }
            catch (IOException cleanup) { error.addSuppressed(cleanup); }
            throw error;
        }
    }

    private static List<Source> displays() throws IOException, InterruptedException {
        Process process = displayWorker("list");
        try {
            var result = new FutureTask<List<Source>>(() -> {
                try (var input = new DataInputStream(process.getInputStream())) {
                    int count = input.readInt();
                    if (count < 0 || count > DisplayCaptureWorker.MAX_DISPLAYS)
                        throw new IOException("Invalid display count");
                    var monitors = new ArrayList<Source>(count);
                    for (int i = 1; i <= count; i++) monitors.add(new Display(i, DisplayCaptureWorker.Monitor.read(input)));
                    return monitors;
                }
            });
            Thread.startVirtualThread(result);
            try { return result.get(4, TimeUnit.SECONDS); }
            catch (ExecutionException | TimeoutException error) {
                throw new IOException("The display list is unavailable", error);
            }
        } finally {
            process.destroyForcibly();
        }
    }

    private record Display(int number, DisplayCaptureWorker.Monitor monitor) implements Source {
        @Override public VideoInput input() { return VideoInput.SCREEN; }
        @Override public Component label() {
            var bounds = monitor.bounds();
            return ClientBridge.text("media_source_monitor", number, bounds.width, bounds.height);
        }

        @Override public void capture(Session session) throws IOException, InterruptedException {
            while (session.active()) {
                var mode = CaptureMode.current(session);
                if (com.sun.jna.Platform.isWindows() && mode.encoded()
                        && monitor.scaleX() == 1 && monitor.scaleY() == 1) {
                    long handle = WindowsGraphicsVideo.monitor(monitor.bounds());
                    WindowsGraphicsVideo.capture(session, mode, "hmonitor", handle, monitor.bounds().width,
                            monitor.bounds().height, () -> WindowsGraphicsVideo.monitor(monitor.bounds()) == handle);
                }
                if (mode.active(session)) captureDisplay(session, mode);
            }
        }

        private void captureDisplay(Session session, CaptureMode mode) throws IOException, InterruptedException {
            var settings = mode.quality().settings();
            try (var frames = new VideoFramePipe(4_000); var queue = new FrameQueue(session)) {
                Process process = displayWorker("capture", Integer.toString(frames.port()));
                try {
                    if (!session.attach(process)) return;
                    try (var request = new DataOutputStream(process.getOutputStream())) {
                        monitor.write(request);
                        int captureWidth = (int) Math.round(monitor.bounds().width * monitor.scaleX());
                        int captureHeight = (int) Math.round(monitor.bounds().height * monitor.scaleY());
                        var cadence = new Cadence();
                        int maxWidth = mode.encoded() ? settings.width() : Math.min(1280, settings.width());
                        int maxHeight = mode.encoded() ? settings.height() : Math.min(720, settings.height());
                        double scale = Math.min(1, Math.min(maxWidth / (double) captureWidth, maxHeight / (double) captureHeight));
                        int width = Math.max(1, (int) (captureWidth * scale));
                        int height = Math.max(1, (int) (captureHeight * scale));
                        while (mode.active(session)) {
                            cadence.await(mode.fps());
                            var image = queue.image(width, height, BufferedImage.TYPE_3BYTE_BGR);
                            request.writeShort(width);
                            request.writeShort(height);
                            request.flush();
                            byte[] pixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
                            frames.read(pixels);
                            queue.offer(image, mode.quality());
                        }
                    }
                } finally {
                    process.destroyForcibly();
                    if (!process.waitFor(2, TimeUnit.SECONDS) && session.active())
                        throw new IOException("Display capture process did not close");
                }
            }
        }
    }

    private record Camera(Path executable, String name, String id) implements Source {
        @Override public VideoInput input() { return VideoInput.CAMERA; }
        @Override public Component label() { return ClientBridge.text("media_source_camera", name); }

        @Override public void capture(Session session) throws IOException, InterruptedException {
            while (session.active()) captureProfile(session.quality(), session);
        }

        private void captureProfile(Quality quality, Session session) throws IOException, InterruptedException {
            var settings = quality.settings();
            String width = Integer.toString(settings.width());
            String height = Integer.toString(settings.height());
            String filters = "fps=" + settings.fps() + ",scale=" + width + ":" + height
                    + ":force_original_aspect_ratio=decrease,pad=" + width + ":" + height + ":(ow-iw)/2:(oh-ih)/2";
            Process process = new ProcessBuilder(executable.toString(), "-hide_banner", "-loglevel", "error", "-nostdin",
                    "-f", "dshow", "-i", "video=" + id, "-map", "0:v:0", "-an", "-vf", filters,
                    "-threads", "1", "-pix_fmt", "bgr24", "-c:v", "rawvideo", "-f", "rawvideo", "pipe:1")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!session.attach(process)) return;
                var image = new BufferedImage(settings.width(), settings.height(), BufferedImage.TYPE_3BYTE_BGR);
                byte[] pixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
                try (var stream = process.getInputStream()) {
                    while (session.active() && session.quality() == quality) {
                        if (stream.readNBytes(pixels, 0, pixels.length) != pixels.length) {
                            if (session.active() && session.quality() == quality)
                                throw new IOException("Camera stopped producing frames");
                            break;
                        }
                        if (session.quality() == quality) session.frame(image);
                    }
                }
            } finally {
                process.destroyForcibly();
                if (!process.waitFor(2, TimeUnit.SECONDS) && session.active())
                    throw new IOException("Camera process did not close");
            }
        }
    }

    private static List<Source> cameras(Path executable) throws IOException, InterruptedException {
        var process = new ProcessBuilder(executable.toString(), "-hide_banner", "-nostdin",
                "-list_devices", "true", "-f", "dshow", "-i", "dummy").redirectErrorStream(true).start();
        try {
            var captured = new java.util.concurrent.FutureTask<>(() -> {
                try (var stream = process.getInputStream()) {
                    return stream.readNBytes(CAMERA_LIST_LIMIT);
                }
            });
            Thread.startVirtualThread(captured);
            if (!process.waitFor(4, TimeUnit.SECONDS)) return List.of();
            byte[] content;
            try { content = captured.get(1, TimeUnit.SECONDS); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException error) {
                return List.of();
            }
            var sources = new ArrayList<Source>();
            String name = null;
            for (String line : new String(content, StandardCharsets.UTF_8).split("\\R")) {
                var device = CAMERA.matcher(line);
                var identifier = DEVICE_ID.matcher(line);
                if (device.matches()) name = device.group(1);
                else {
                    if (name != null && identifier.matches()) sources.add(new Camera(executable, name, identifier.group(1)));
                    name = null;
                }
            }
            return sources;
        } finally {
            process.destroyForcibly();
        }
    }

    static Path ffmpeg() {
        String paths = System.getenv("PATH");
        if (paths == null) return null;
        for (String entry : paths.split(Pattern.quote(java.io.File.pathSeparator))) {
            try {
                Path directory = Path.of(entry);
                if (!directory.isAbsolute()) continue;
                Path candidate = directory.resolve(com.sun.jna.Platform.isWindows() ? "ffmpeg.exe" : "ffmpeg");
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return candidate;
            } catch (InvalidPathException ignored) { }
        }
        return null;
    }
}
