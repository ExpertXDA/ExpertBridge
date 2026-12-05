package dev.expertbridge.client;

import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.core.H264AccessUnit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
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
    private static final int MAX_PIPE_HEADER = 65_536;
    private static final boolean SOFTWARE_DECODER = Boolean.getBoolean("expertbridge.video.software-decoder");

    private final Process process;
    private final DataInputStream input;
    private final H264AccessUnit.Size size;
    private boolean readHeader;

    private LiveVideoCodec(List<String> arguments, H264AccessUnit.Size size) throws IOException {
        if (FFMPEG == null) throw new IOException("FFmpeg is missing");
        var command = new ArrayList<>(List.of(FFMPEG.toString(), "-hide_banner", "-loglevel", "error", "-nostdin",
                "-max_alloc", "33554432"));
        command.addAll(arguments);
        process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        input = new DataInputStream(process.getInputStream());
        this.size = size;
    }

    static boolean available() { return FFMPEG != null; }

    static H264AccessUnit.Size captureSize(BufferedImage image, VideoCapture.Quality quality) {
        double scale = Math.min(1, Math.min(quality.width / (double) image.getWidth(), quality.height / (double) image.getHeight()));
        return new H264AccessUnit.Size((int) (image.getWidth() * scale) & ~1, (int) (image.getHeight() * scale) & ~1);
    }

    static LiveVideoCodec encoder(H264AccessUnit.Size size, VideoCapture.Quality quality) throws IOException {
        String extent = size.width() + "x" + size.height();
        String rate = Integer.toString(quality.bytesPerSecond * 8);
        return new LiveVideoCodec(List.of("-protocol_whitelist", "pipe", "-f", "rawvideo", "-pixel_format", "bgr24",
                "-video_size", extent, "-framerate", Integer.toString(quality.fps), "-i", "pipe:0",
                "-an", "-filter_threads", "1", "-vf", "format=yuv420p", "-c:v", "h264_nvenc", "-profile:v", "baseline",
                "-preset", "p1", "-tune", "ull", "-g", "1", "-bf", "0", "-rc-lookahead", "0", "-delay", "0",
                "-zerolatency", "1", "-forced-idr", "1", "-aud", "1", "-slices", "1", "-b:v", rate, "-maxrate", rate,
                "-bufsize", Integer.toString(quality.bytesPerSecond * 8 / quality.fps),
                "-bsf:v", "filter_units=pass_types=5|7|8|9", "-tag:v", "H264", "-flush_packets", "1",
                "-f", "avi", "pipe:1"), size);
    }

    static LiveVideoCodec decoder(H264AccessUnit.Size size, boolean hardware) throws IOException {
        var command = new ArrayList<String>();
        if (hardware) command.addAll(List.of("-hwaccel", "cuda", "-hwaccel_output_format", "cuda"));
        command.addAll(List.of("-protocol_whitelist", "pipe", "-f", "avi", "-fflags", "+noparse+nofillin",
                "-max_pixels", Integer.toString(H264AccessUnit.MAX_WIDTH * H264AccessUnit.MAX_HEIGHT),
                "-fpsprobesize", "0", "-probesize", "32", "-analyzeduration", "1", "-flags", "+low_delay", "-threads", "1",
                "-c:v", "h264", "-i", "pipe:0", "-an", "-filter_threads", "1"));
        if (hardware) command.addAll(List.of("-vf", "hwdownload,format=nv12,format=rgb24"));
        command.addAll(List.of("-threads:v", "1", "-pix_fmt", "rgb24", "-fps_mode", "passthrough",
                "-f", "rawvideo", "-flush_packets", "1", "pipe:1"));
        return new LiveVideoCodec(command, size);
    }

    H264AccessUnit.Size size() { return size; }
    static boolean hardwareDecode() { return !SOFTWARE_DECODER; }

    byte[] encode(BufferedImage original) throws IOException {
        var image = new BufferedImage(size.width(), size.height(), BufferedImage.TYPE_3BYTE_BGR);
        var graphics = image.createGraphics();
        try { graphics.drawImage(original, 0, 0, size.width(), size.height(), null); }
        finally { graphics.dispose(); }
        var pixels = ((java.awt.image.DataBufferByte) image.getRaster().getDataBuffer()).getData();
        return H264AccessUnit.pack(size.width(), size.height(), exchange(pixels, () -> {
            if (!readHeader) {
                readAviHeader();
                readHeader = true;
            }
            if (!readTag().equals("00dc")) throw new IOException("Invalid video encoder packet");
            int length = readLength();
            if (length < 16 || length > Format.H264_IDR.limit() - 4) throw new IOException("Video encoder packet limit");
            byte[] annexB = readExact(length);
            if ((length & 1) != 0) input.readUnsignedByte();
            return annexB;
        }));
    }

    int[] decode(byte[] unit) throws IOException {
        byte[] chunk = chunk("00dc", H264AccessUnit.annexB(unit));
        if (!readHeader) {
            var bytes = new ByteArrayOutputStream();
            bytes.writeBytes(aviHeader(size));
            bytes.writeBytes(chunk);
            chunk = bytes.toByteArray();
            readHeader = true;
        }
        byte[] rgb = exchange(chunk, () -> readExact(size.width() * size.height() * 3));
        int[] pixels = new int[rgb.length / 3];
        for (int i = 0, byteIndex = 0; i < pixels.length; i++) {
            int red = rgb[byteIndex++] & 255;
            int green = rgb[byteIndex++] & 255;
            int blue = rgb[byteIndex++] & 255;
            pixels[i] = 0xff000000 | red << 16 | green << 8 | blue;
        }
        return pixels;
    }

    private byte[] exchange(byte[] bytes, java.util.concurrent.Callable<byte[]> response) throws IOException {
        var operation = new FutureTask<>(() -> {
            var sink = process.getOutputStream();
            sink.write(bytes);
            sink.flush();
            return response.call();
        });
        Thread.startVirtualThread(operation);
        try {
            return operation.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            close();
            throw new IOException("Video codec interrupted", stopped);
        } catch (TimeoutException | ExecutionException failed) {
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

    @Override public void close() { process.destroyForcibly(); }
}
