package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.H264AccessUnit;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One bounded frame per request to a local FFmpeg process. AVI framing is private to the pipe. */
final class LiveVideoCodec implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("ExpertBridge/Video");
    private static final Path FFMPEG = VideoCapture.ffmpeg();
    private static final int TIMEOUT_MS = 850;
    private static final int GRAPHICS_SHUTDOWN_MS = 500;
    private static final int MAX_PIPE_HEADER = 65_536;
    private static final boolean SOFTWARE_DECODER = Boolean.getBoolean("expertbridge.video.software-decoder");

    private final Process process;
    private final DataInputStream input;
    private final H264AccessUnit.Size size;
    private final VideoFramePipe rawOutput;
    private final ExecutorService processIo;
    private FutureTask<byte[]> captureRead;
    private boolean readHeader;
    private BufferedImage encodeImage;
    private ByteBuffer packedPixels;

    private LiveVideoCodec(List<String> arguments, H264AccessUnit.Size size, VideoFramePipe rawOutput) throws IOException {
        if (FFMPEG == null) throw new IOException("FFmpeg is missing");
        var command = new ArrayList<>(List.of(FFMPEG.toString(), "-hide_banner", "-loglevel", "error",
                "-max_alloc", "33554432"));
        command.addAll(arguments);
        process = new ProcessBuilder(command).redirectError(VideoPipelineMetrics.enabled()
                ? ProcessBuilder.Redirect.INHERIT : ProcessBuilder.Redirect.DISCARD).start();
        input = new DataInputStream(process.getInputStream());
        this.size = size;
        this.rawOutput = rawOutput;
        // Windows process pipes can block a Java 21 carrier. Use one worker for the lifetime of each codec.
        processIo = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().daemon().name("ExpertBridge video codec I/O").factory());
    }

    static boolean available() { return FFMPEG != null; }

    static H264AccessUnit.Size captureSize(BufferedImage image, VideoCapture.Quality quality) {
        return captureSize(image.getWidth(), image.getHeight(), quality);
    }

    static H264AccessUnit.Size captureSize(int width, int height, VideoCapture.Quality quality) {
        var settings = quality.settings();
        double scale = Math.min(1, Math.min(settings.width() / (double) width, settings.height() / (double) height));
        return new H264AccessUnit.Size((int) (width * scale) & ~1, (int) (height * scale) & ~1);
    }

    static LiveVideoCodec encoder(H264AccessUnit.Size size, VideoCapture.Quality quality, boolean hardware) throws IOException {
        var settings = quality.settings();
        String extent = size.width() + "x" + size.height();
        var command = new ArrayList<>(List.of("-nostdin", "-protocol_whitelist", "pipe", "-f", "rawvideo", "-pixel_format", "bgr0",
                "-video_size", extent, "-framerate", Integer.toString(settings.fps()), "-i", "pipe:0",
                "-an", "-filter_threads", "1"));
        command.addAll(encoderOptions(settings, hardware));
        return new LiveVideoCodec(command, size, null);
    }

    static LiveVideoCodec graphicsCapture(String target, long handle, H264AccessUnit.Size size,
                                          VideoCapture.Quality quality) throws IOException {
        var settings = quality.settings();
        String filter = "gfxcapture=" + target + "=" + Long.toUnsignedString(handle)
                + ":max_framerate=" + (settings.fps() * 2) + ":capture_cursor=0"
                + ":width=" + size.width() + ":height=" + size.height() + ":resize_mode=scale_aspect"
                + graphicsCadence(settings.fps());
        var command = new ArrayList<>(List.of("-stdin", "-filter_complex", filter, "-an"));
        command.addAll(encoderOptions(settings, true));
        return new LiveVideoCodec(command, size, null);
    }

    static String graphicsCadence(int fps) {
        // WGC emits nothing while a window is static. Do not encode the entire gap as duplicate IDRs on resume.
        return ",setpts='if(N,PREV_OUTPTS+min(max(PTS-PREV_INPTS,1),3/(" + fps + "*TB)),0)',fps=" + fps;
    }

    private static List<String> encoderOptions(VideoSettings.Profile settings, boolean hardware) {
        // Reserve room in the configured wire budget for IDR size variation and framing.
        int rate = settings.bytesPerSecond() * 8 * 9 / 10;
        String bitrate = Integer.toString(rate);
        var command = new ArrayList<String>();
        // The quarter-resolution first pass estimates IDR size without buffering a future frame.
        command.addAll(hardware
                ? List.of("-c:v", "h264_nvenc", "-preset", "p1", "-tune", "ull", "-rc-lookahead", "0", "-delay", "0",
                        "-zerolatency", "1", "-forced-idr", "1", "-aud", "1", "-rc", "cbr", "-multipass", "qres")
                // Frame threading waits for a future frame, whereas this pipe requests one IDR at a time.
                : List.of("-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "ultrafast", "-tune", "zerolatency",
                        "-threads", "1"));
        command.addAll(List.of("-profile:v", "baseline", "-g", "1", "-bf", "0", "-slices", "1", "-b:v", bitrate, "-maxrate", bitrate,
                "-bufsize", Integer.toString(rate / settings.fps()),
                "-bsf:v", "filter_units=pass_types=5|7|8|9", "-tag:v", "H264", "-flush_packets", "1",
                "-f", "avi", "pipe:1"));
        return command;
    }

    static LiveVideoCodec decoder(H264AccessUnit.Size size, boolean hardware) throws IOException {
        var command = new ArrayList<>(List.of("-nostdin"));
        if (hardware) command.addAll(List.of("-hwaccel", "cuda", "-hwaccel_output_format", "cuda"));
        command.addAll(List.of("-protocol_whitelist", "pipe", "-f", "avi", "-fflags", "+noparse+nofillin",
                "-max_pixels", Integer.toString(H264AccessUnit.MAX_WIDTH * H264AccessUnit.MAX_HEIGHT),
                "-fpsprobesize", "0", "-probesize", "32", "-analyzeduration", "1", "-flags", "+low_delay", "-threads", "1",
                "-c:v", "h264", "-i", "pipe:0", "-an", "-filter_threads", "1"));
        if (hardware) command.addAll(List.of("-vf", "hwdownload,format=nv12"));
        var rawOutput = new VideoFramePipe(TIMEOUT_MS);
        command.addAll(List.of("-threads:v", "1", "-pix_fmt", "nv12", "-fps_mode", "passthrough",
                "-f", "rawvideo", "-flush_packets", "1",
                "tcp://127.0.0.1:" + rawOutput.port() + "?tcp_nodelay=1&send_buffer_size=1048576"));
        try {
            return new LiveVideoCodec(command, size, rawOutput);
        } catch (IOException | RuntimeException failure) {
            rawOutput.close();
            throw failure;
        }
    }

    H264AccessUnit.Size size() { return size; }
    Process process() { return process; }
    static boolean hardwareDecode() { return !SOFTWARE_DECODER; }

    byte[] encode(BufferedImage original) throws IOException {
        if (packedPixels == null) packedPixels = littleEndian(size.width() * size.height() * Integer.BYTES);
        var image = original;
        if (image.getType() != BufferedImage.TYPE_INT_RGB || image.getWidth() != size.width() || image.getHeight() != size.height()) {
            if (encodeImage == null) encodeImage = new BufferedImage(size.width(), size.height(), BufferedImage.TYPE_INT_RGB);
            var graphics = encodeImage.createGraphics();
            try { graphics.drawImage(original, 0, 0, size.width(), size.height(), null); }
            finally { graphics.dispose(); }
            image = encodeImage;
        }
        packedPixels.asIntBuffer().put(((DataBufferInt) image.getRaster().getDataBuffer()).getData());
        return exchange(packedPixels.array(), this::readEncodedFrame);
    }

    byte[] nextCaptureFrame(boolean started) throws IOException {
        if (captureRead == null) {
            captureRead = new FutureTask<>(this::readEncodedFrame);
            processIo.execute(captureRead);
        }
        try {
            var frame = readResult(captureRead, started ? 1_000 : 2_800);
            captureRead = null;
            return frame;
        } catch (TimeoutException timeout) {
            // Keep the outstanding read alive. The source may simply be waiting for a repaint.
            if (started) return null;
            throw new IOException("Windows capture did not produce its first frame", timeout);
        }
    }

    private byte[] readEncodedFrame() throws IOException {
        if (!readHeader) {
            readAviHeader();
            readHeader = true;
        }
        if (!readTag().equals("00dc")) throw new IOException("Invalid video encoder packet");
        int length = readLength();
        if (length < 16 || length > Format.H264_IDR.limit() - 4) throw new IOException("Video encoder packet limit");
        byte[] annexB = readExact(length);
        if ((length & 1) != 0) input.readUnsignedByte();
        return H264AccessUnit.pack(size.width(), size.height(), annexB);
    }

    void decode(byte[] unit, byte[] pixels) throws IOException {
        byte[] chunk = chunk("00dc", H264AccessUnit.annexB(unit));
        if (!readHeader) {
            var bytes = new ByteArrayOutputStream();
            bytes.writeBytes(aviHeader(size));
            bytes.writeBytes(chunk);
            chunk = bytes.toByteArray();
            readHeader = true;
        }
        exchange(chunk, () -> {
            rawOutput.read(pixels);
            return pixels;
        });
    }

    private byte[] exchange(byte[] bytes, java.util.concurrent.Callable<byte[]> response) throws IOException {
        return await(new FutureTask<>(() -> {
            var sink = process.getOutputStream();
            sink.write(bytes);
            sink.flush();
            return response.call();
        }), TIMEOUT_MS);
    }

    private byte[] await(FutureTask<byte[]> operation, int timeout) throws IOException {
        processIo.execute(operation);
        try {
            return readResult(operation, timeout);
        } catch (TimeoutException failed) {
            close();
            throw new IOException("Video codec did not complete a frame", failed);
        }
    }

    private byte[] readResult(FutureTask<byte[]> operation, int timeout) throws IOException, TimeoutException {
        try {
            return operation.get(timeout, TimeUnit.MILLISECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            close();
            throw new IOException("Video codec interrupted", stopped);
        } catch (ExecutionException failed) {
            close();
            throw new IOException("Video codec did not complete a frame", failed);
        }
    }

    private void readAviHeader() throws IOException {
        if (!readTag().equals("RIFF")) throw new IOException("Invalid video encoder container");
        readLength();
        if (!readTag().equals("AVI ")) throw new IOException("Invalid video encoder header");
        for (int remaining = MAX_PIPE_HEADER; remaining > 8; ) {
            String tag = readTag();
            int length = readLength();
            if (tag.equals("LIST")) {
                if (readTag().equals("movi")) return;
                if (length < 4) throw new IOException("Invalid AVI list");
                length -= 4;
            }
            if (length < 0 || length > remaining - 8) throw new IOException("AVI header limit");
            int padded = length + (length & 1);
            input.skipNBytes(padded);
            remaining -= 8 + padded;
        }
        throw new IOException("Missing AVI video stream");
    }

    private String readTag() throws IOException { return new String(readExact(4), StandardCharsets.US_ASCII); }
    private int readLength() throws IOException { return Integer.reverseBytes(input.readInt()); }

    private byte[] readExact(int length) throws IOException {
        byte[] data = input.readNBytes(length);
        if (data.length != length) throw new EOFException("Video codec pipe closed");
        return data;
    }

    private static byte[] aviHeader(H264AccessUnit.Size size) {
        // Container timing is private to the decoder. Frames are uploaded on arrival.
        var main = littleEndian(56);
        main.putInt(100_000).position(24);
        main.putInt(1).putInt(0).putInt(size.width()).putInt(size.height());
        var stream = littleEndian(56);
        tag(stream, "vids");
        tag(stream, "H264");
        stream.position(20);
        stream.putInt(1).putInt(10).position(40);
        stream.putInt(-1).putInt(0).putShort((short) 0).putShort((short) 0);
        stream.putShort((short) size.width()).putShort((short) size.height());
        var bitmap = littleEndian(40);
        bitmap.putInt(40).putInt(size.width()).putInt(size.height()).putShort((short) 1).putShort((short) 24);
        tag(bitmap, "H264");
        var streamList = chunk("LIST", concatenate(ascii("strl"), chunk("strh", stream.array()), chunk("strf", bitmap.array())));
        var headers = chunk("LIST", concatenate(ascii("hdrl"), chunk("avih", main.array()), streamList));
        return concatenate(ascii("RIFF"), littleEndian(4).putInt(-1).array(), ascii("AVI "), headers,
                ascii("LIST"), littleEndian(4).putInt(-1).array(), ascii("movi"));
    }

    private static byte[] chunk(String tag, byte[] bytes) {
        var buffer = littleEndian(8 + bytes.length + (bytes.length & 1));
        tag(buffer, tag);
        return buffer.putInt(bytes.length).put(bytes).array();
    }

    private static byte[] concatenate(byte[]... parts) {
        var bytes = new ByteArrayOutputStream();
        for (var part : parts) bytes.writeBytes(part);
        return bytes.toByteArray();
    }

    private static ByteBuffer littleEndian(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
    private static void tag(ByteBuffer buffer, String tag) { buffer.put(ascii(tag)); }
    private static byte[] ascii(String value) { return value.getBytes(StandardCharsets.US_ASCII); }

    static void report(String change) { LOG.info(change); }

    void finishGraphicsCapture() throws InterruptedException {
        if (!process.isAlive()) return;
        // Drain the encoder output so a full pipe cannot block FFmpeg before it reads the quit command.
        processIo.execute(() -> {
            try { input.transferTo(OutputStream.nullOutputStream()); }
            catch (IOException closed) { /* Process termination closes the pipe. */ }
        });
        try {
            var commands = process.getOutputStream();
            commands.write('q');
            commands.flush();
            process.waitFor(GRAPHICS_SHUTDOWN_MS, TimeUnit.MILLISECONDS);
        } catch (IOException closed) {
            // The child can exit before it reads the command.
        }
    }

    @Override public void close() {
        if (rawOutput != null) rawOutput.close();
        process.destroyForcibly();
        processIo.shutdownNow();
    }
}
