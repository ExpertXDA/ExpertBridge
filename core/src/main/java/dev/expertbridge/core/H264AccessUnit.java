package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Format;
import java.util.Arrays;

/** Bounded, progressive 4:2:0 H.264 frames. Each packet carries its own SPS and PPS. */
public final class H264AccessUnit {
    public static final int MAX_WIDTH = 2560;
    public static final int MAX_HEIGHT = 1440;
    private static final int PREFIX = 4;
    private static final int MAX_PARAMETER_SET = 256;

    public record Size(int width, int height) { }

    private H264AccessUnit() { }

    public static byte[] pack(int width, int height, byte[] annexB) {
        if (annexB.length > Format.H264_IDR.limit() - PREFIX || !validSize(width, height))
            throw new IllegalArgumentException("H.264 frame size");
        var packet = new byte[annexB.length + PREFIX];
        packet[0] = (byte) (width >>> 8);
        packet[1] = (byte) width;
        packet[2] = (byte) (height >>> 8);
        packet[3] = (byte) height;
        System.arraycopy(annexB, 0, packet, PREFIX, annexB.length);
        if (!valid(packet)) throw new IllegalArgumentException("H.264 frame is not an independent IDR");
        return packet;
    }

    public static Size size(byte[] packet) {
        return new Size((packet[0] & 255) << 8 | packet[1] & 255, (packet[2] & 255) << 8 | packet[3] & 255);
    }

    public static byte[] annexB(byte[] packet) { return Arrays.copyOfRange(packet, PREFIX, packet.length); }

    public static boolean valid(byte[] packet) {
        if (packet.length < 20 || packet.length > Format.H264_IDR.limit() || startCode(packet, PREFIX) == 0) return false;
        var declared = size(packet);
        if (!validSize(declared.width(), declared.height())) return false;
        int previous = 0;
        for (int start = PREFIX; start < packet.length; ) {
            int header = start + startCode(packet, start);
            if (header >= packet.length || (packet[header] & 128) != 0) return false;
            int type = packet[header] & 31;
            int next = header + 1;
            while (next < packet.length && startCode(packet, next) == 0) next++;
            int length = next - header - 1;
            if (length <= 0) return false;
            switch (type) {
                case 9 -> { if (previous != 0 || length != 1) return false; }
                case 7 -> {
                    if (previous != 0 && previous != 9 || length > MAX_PARAMETER_SET
                            || !declared.equals(parseSps(packet, header + 1, next))) return false;
                }
                case 8 -> { if (previous != 7 || length > MAX_PARAMETER_SET) return false; }
                case 5 -> { return previous == 8 && next == packet.length; }
                default -> { return false; }
            }
            previous = type;
            start = next;
        }
        return false;
    }

    private static int startCode(byte[] bytes, int at) {
        if (at + 2 >= bytes.length || bytes[at] != 0 || bytes[at + 1] != 0) return 0;
        if (bytes[at + 2] == 1) return 3;
        return at + 3 < bytes.length && bytes[at + 2] == 0 && bytes[at + 3] == 1 ? 4 : 0;
    }

    private static boolean validSize(int width, int height) {
        return width >= 64 && width <= MAX_WIDTH && height >= 32 && height <= MAX_HEIGHT
                && (width & 1) == 0 && (height & 1) == 0;
    }

    private static Size parseSps(byte[] data, int first, int end) {
        byte[] rbsp = new byte[end - first];
        int zeroes = 0;
        int count = 0;
        for (int index = first; index < end; index++) {
            int value = data[index] & 255;
            if (zeroes == 2 && value == 3) {
                zeroes = 0;
                continue;
            }
            rbsp[count++] = data[index];
            zeroes = value == 0 ? zeroes + 1 : 0;
        }
        try {
            var bits = new Bits(rbsp, count * 8);
            if (bits.read(8) != 66) return null;
            bits.read(8); // constraint flags
            if (bits.read(8) > 51 || bits.ue() > 31 || bits.ue() > 12) return null;
            int order = bits.ue();
            if (order == 0 && bits.ue() > 12 || order == 1 || order > 2) return null;
            if (bits.ue() > 4) return null;
            bits.read(1); // gaps in frame_num
            int codedWidth = (bits.ue() + 1) * 16;
            int codedHeight = (bits.ue() + 1) * 16;
            if (codedWidth > MAX_WIDTH || codedHeight > MAX_HEIGHT || bits.read(1) != 1) return null;
            bits.read(1); // direct 8x8 inference
            if (bits.read(1) == 0) return new Size(codedWidth, codedHeight);
            int cropX = (bits.ue() + bits.ue()) * 2;
            int cropY = (bits.ue() + bits.ue()) * 2;
            return new Size(codedWidth - cropX, codedHeight - cropY);
        } catch (IllegalArgumentException incomplete) {
            return null;
        }
    }

    private static final class Bits {
        private final byte[] data;
        private final int end;
        private int index;

        Bits(byte[] data, int end) { this.data = data; this.end = end; }

        int read(int count) {
            if (index + count > end) throw new IllegalArgumentException("Truncated H.264 parameters");
            int value = 0;
            while (count-- > 0) {
                value = value << 1 | (data[index / 8] >> (7 - index % 8) & 1);
                index++;
            }
            return value;
        }

        int ue() {
            int leading = 0;
            while (read(1) == 0) {
                if (++leading > 15) throw new IllegalArgumentException("H.264 parameter out of range");
            }
            return (1 << leading) - 1 + read(leading);
        }
    }
}
