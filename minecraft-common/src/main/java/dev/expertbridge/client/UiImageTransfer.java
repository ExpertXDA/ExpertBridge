package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;
import dev.expertbridge.api.AttachmentInput;
import dev.expertbridge.core.MultimediaTls;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.spi.ImageReaderSpi;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.net.ssl.HttpsURLConnection;
import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Proxy;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Deadline-bounded transfer and decoding. Only validated pixels leave the worker. */
final class UiImageTransfer {
    private static final long MAX_DECODED_PIXELS = 12L * 1024 * 1024;
    private static final long MAX_ANIMATION_MILLIS = 30000;

    record Frame(int[] pixels, int millis) {}
    record Image(int width, int height, List<Frame> frames, long durationMillis) {}
    record Selection(byte[] bytes, MediaView.Format format, BufferedImage preview, String fileName) {
        Selection(byte[] bytes, MediaView.Format format, BufferedImage preview) { this(bytes, format, preview, ""); }
    }

    private UiImageTransfer() {}

    static Image load(MediaView view) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        return decode(fetch(view, deadline), view.content(), view.animate(), deadline);
    }

    static void save(MediaView view, java.nio.file.Path target) throws Exception {
        save(view, target, progress -> {});
    }

    static void save(MediaView view, java.nio.file.Path target, java.util.function.IntConsumer progress) throws Exception {
        byte[] verified = fetch(view, System.nanoTime() + TimeUnit.SECONDS.toNanos(12), progress);
        java.nio.file.Files.write(target, verified, java.nio.file.StandardOpenOption.CREATE_NEW);
        progress.accept(100);
    }

    static byte[] fetch(MediaView view, long deadline) throws Exception {
        return fetch(view, deadline, progress -> {});
    }

    private static byte[] fetch(MediaView view, long deadline, java.util.function.IntConsumer progress) throws Exception {
        var ref = view.content();
        validateLive(ref, deadline);
        var connection = (HttpsURLConnection) view.origin().resolve(ref.path()).toURL().openConnection(Proxy.NO_PROXY);
        String pin = MediaView.httpsPin(view.origin());
        if (!pin.isEmpty()) connection.setSSLSocketFactory(pinnedHttps(pin).getSocketFactory());
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", ref.format().mime());
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("Authorization", "Bearer " + ref.bearer());
        byte[] bytes = new byte[ref.bytes()];
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Media unavailable");
            long length = connection.getContentLengthLong();
            if (length >= 0 && length != bytes.length) throw new IOException("Media length mismatch");
            try (var input = connection.getInputStream()) {
                for (int offset = 0; offset < bytes.length;) {
                    validateLive(ref, deadline);
                    int count = input.read(bytes, offset, Math.min(16384, bytes.length - offset));
                    if (count < 0) throw new IOException("Truncated media");
                    offset += count;
                    progress.accept(Math.min(99, (int) (offset * 100L / bytes.length)));
                }
                if (input.read() != -1) throw new IOException("Media body exceeds its lease");
            }
        } finally { connection.disconnect(); }
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        if (!actual.equals(ref.sha256())) throw new IOException("Media hash mismatch");
        validateLive(ref, deadline);
        return bytes;
    }

    static Selection inspect(byte[] bytes, AttachmentInput input) throws IOException {
        if (bytes.length == 0 || bytes.length > input.maximumBytes()) throw new IOException("Attachment size limit");
        try (var source = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = imageReader(source, bytes);
            try {
                var format = MediaView.Format.valueOf(reader.getFormatName().toUpperCase(java.util.Locale.ROOT));
                if (!input.formats().contains(format)) throw new IOException("Image format declined");
                reader.setInput(source, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height > MediaView.MAX_PIXELS)
                    throw new IOException("Attachment dimensions exceed limits");
                var params = reader.getDefaultReadParam();
                int subsampling = Math.max(1, Math.max(width, height) / 160);
                params.setSourceSubsampling(subsampling, subsampling, 0, 0);
                return new Selection(bytes, format, reader.read(0, params));
            } finally { reader.dispose(); }
        }
    }

    static String upload(AttachmentInput input, Selection selection, java.util.concurrent.atomic.AtomicInteger progress)
            throws IOException {
        long now = System.currentTimeMillis();
        if (input.expiresAtMillis() <= now || input.expiresAtMillis() - now > TimeUnit.MINUTES.toMillis(30))
            throw new IOException("Attachment lease expired");
        var builder = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3))
                .followRedirects(java.net.http.HttpClient.Redirect.NEVER);
        String pin = MediaView.httpsPin(input.origin());
        if (!pin.isEmpty()) builder.sslContext(pinnedHttps(pin));
        var client = builder.build();
        var bytes = selection.bytes();
        var source = java.net.http.HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes) {
            @Override public synchronized int read(byte[] target, int offset, int length) {
                int count = super.read(target, offset, length);
                progress.set(Math.min(99, (int) (pos * 100L / bytes.length)));
                return count;
            }
        });
        var builderRequest = java.net.http.HttpRequest.newBuilder(input.origin().resolve(input.path()))
                .timeout(java.time.Duration.ofSeconds(15)).header("Authorization", "Bearer " + input.bearer())
                .header("Content-Type", selection.format().mime()).header("Accept", "text/plain");
        if (selection.format() == MediaView.Format.FILE) {
            String name = java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(selection.fileName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            builderRequest.header(MediaView.FILE_NAME_HEADER, name);
        }
        var request = builderRequest
                .POST(java.net.http.HttpRequest.BodyPublishers.fromPublisher(source, bytes.length)).build();
        var transfer = client.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream());
        try {
            var response = transfer.get(16, TimeUnit.SECONDS);
            try (var body = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() > 299)
                    throw new IOException("Attachment service declined upload");
                var read = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try { return body.readNBytes(97); }
                    catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
                });
                String result = new String(read.get(3, TimeUnit.SECONDS), java.nio.charset.StandardCharsets.US_ASCII);
                if (!AttachmentInput.validId(result)) throw new IOException("Invalid attachment receipt");
                progress.set(100);
                return result;
            }
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new IOException("Upload cancelled");
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new IOException("Attachment service unavailable");
        } finally { transfer.cancel(true); }
    }

    private static javax.net.ssl.SSLContext pinnedHttps(String pin) throws IOException {
        try {
            return MultimediaTls.pinnedHttpsClient(HexFormat.of().parseHex(pin));
        } catch (java.security.GeneralSecurityException error) {
            throw new IOException("Cannot configure the media HTTPS pin", error);
        }
    }

    static Image decode(byte[] bytes, MediaView.Ref ref, boolean animate, long deadline) throws IOException {
        validateLive(ref, deadline);
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = imageReader(input, bytes);
            try {
                if (!reader.getFormatName().equalsIgnoreCase(ref.format().name())) throw new IOException("Media format mismatch");
                reader.setInput(input, false, false);
                if (ref.format() == MediaView.Format.GIF) return gif(reader, ref, animate, deadline);
                size(ref, reader.getWidth(0), reader.getHeight(0));
                return new Image(ref.width(), ref.height(), List.of(new Frame(pixels(reader.read(0)), 0)), 0);
            } finally { reader.dispose(); }
        }
    }

    private static ImageReader imageReader(MemoryCacheImageInputStream input, byte[] bytes) throws IOException {
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            try {
                var provider = (ImageReaderSpi) Class.forName("dev.expertbridge.internal.imagecodec.imageio.plugins.webp.WebPImageReaderSpi")
                        .getConstructor().newInstance();
                if (!provider.canDecodeInput(input)) throw new IOException("Invalid WebP image");
                input.seek(0);
                return provider.createReaderInstance();
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                throw new IOException("WebP decoder unavailable");
            }
        }
        var readers = ImageIO.getImageReaders(input);
        if (!readers.hasNext()) throw new IOException("Image format unavailable");
        return readers.next();
    }

    private static Image gif(ImageReader reader, MediaView.Ref ref, boolean animate, long deadline) throws IOException {
        Node stream = reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
        var logical = child(stream, "LogicalScreenDescriptor").getAttributes();
        size(ref, integer(logical, "logicalScreenWidth"), integer(logical, "logicalScreenHeight"));
        var canvas = new BufferedImage(ref.width(), ref.height(), BufferedImage.TYPE_INT_ARGB);
        var frames = new ArrayList<Frame>();
        long length = 0;
        int maxFrames = animate ? (int) Math.min(90, MAX_DECODED_PIXELS / ((long) ref.width() * ref.height())) : 1;
        for (int i = 0; i < maxFrames; i++) {
            validateLive(ref, deadline);
            Node meta;
            try { meta = reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0"); }
            catch (IndexOutOfBoundsException end) { break; }
            var rect = child(meta, "ImageDescriptor").getAttributes();
            int x = integer(rect, "imageLeftPosition"), y = integer(rect, "imageTopPosition");
            int width = reader.getWidth(i), height = reader.getHeight(i);
            if (x < 0 || y < 0 || width < 1 || height < 1 || (long) x + width > ref.width() || (long) y + height > ref.height())
                throw new IOException("GIF frame exceeds its canvas");
            Node extension = child(meta, "GraphicControlExtension");
            var attrs = extension == null ? null : extension.getAttributes();
            String disposal = attrs == null ? "none" : attrs.getNamedItem("disposalMethod").getNodeValue();
            int millis = attrs == null ? 100 : Math.clamp(integer(attrs, "delayTime") * 10, 50, 2000);
            if (length + millis > MAX_ANIMATION_MILLIS) break;
            int[] previous = disposal.equals("restoreToPrevious") ? pixels(canvas) : null;
            var graphics = canvas.createGraphics();
            try {
                graphics.drawImage(reader.read(i), x, y, null);
                frames.add(new Frame(pixels(canvas), millis));
                if (disposal.equals("restoreToBackgroundColor")) {
                    graphics.setComposite(AlphaComposite.Clear);
                    graphics.fillRect(x, y, width, height);
                }
            } finally { graphics.dispose(); }
            if (previous != null) canvas.setRGB(0, 0, canvas.getWidth(), canvas.getHeight(), previous, 0, canvas.getWidth());
            length += millis;
        }
        if (frames.isEmpty()) throw new IOException("Empty GIF");
        return new Image(ref.width(), ref.height(), List.copyOf(frames), length);
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static Node child(Node root, String name) {
        for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling())
            if (node.getNodeName().equals(name)) return node;
        return null;
    }

    private static int integer(NamedNodeMap attrs, String name) {
        return Integer.parseInt(attrs.getNamedItem(name).getNodeValue());
    }

    private static void size(MediaView.Ref ref, int width, int height) throws IOException {
        if (ref.width() != width || ref.height() != height) throw new IOException("Media dimensions mismatch");
    }

    private static void validateLive(MediaView.Ref ref, long deadline) throws IOException {
        long now = System.currentTimeMillis();
        if (ref.expiresAtMillis() <= now || ref.expiresAtMillis() - now > TimeUnit.MINUTES.toMillis(30)
                || Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0)
            throw new IOException("Media lease expired or cancelled");
    }
}
