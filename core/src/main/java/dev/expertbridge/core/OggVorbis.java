package dev.expertbridge.core;

import java.util.Objects;

/** Strict metadata inspection for bounded, single-stream Ogg Vorbis audio. */
public final class OggVorbis {
    public static final int MAX_ENCODED_BYTES = 2 * 1024 * 1024;
    public static final long MAX_PCM_BYTES = 16L * 1024 * 1024;
    public static final int MIN_RATE = 8_000, MAX_RATE = 96_000, MAX_CHANNELS = 2, MAX_SECONDS = 120;
    private static final byte[] VORBIS = {'v', 'o', 'r', 'b', 'i', 's'};
    private static final int[] CRC = crcTable();

    private OggVorbis() {}

    public record Metadata(int rate, int channels, long granuleFrames, long maxDecodedFrames, long pcmBytes) {}

    public static Metadata inspect(byte[] encoded) {
        Objects.requireNonNull(encoded);
        if (encoded.length < 27 || encoded.length > MAX_ENCODED_BYTES)
            throw new IllegalArgumentException("Ogg size");
        return new Inspector(encoded).inspect();
    }

    private static final class Inspector {
        private final byte[] data;
        private final byte[] packetPrefix = new byte[30];
        private int offset, serial, packetNumber, packetLength, prefixLength, rate, channels, maxPacketFrames;
        private long audioPackets;
        private long expectedSequence, lastGranule = -1, finalGranule = -1;
        private boolean haveSerial, eos;

        private Inspector(byte[] data) { this.data = data; }

        private Metadata inspect() {
            while (offset < data.length) page();
            if (!eos || packetLength != 0 || packetNumber < 4 || finalGranule < 1 || rate == 0)
                throw new IllegalArgumentException("Ogg stream");
            long maxDecodedFrames = audioPackets * maxPacketFrames;
            if (finalGranule > maxDecodedFrames) throw new IllegalArgumentException("Vorbis granule");
            if (maxDecodedFrames > (long) rate * MAX_SECONDS)
                throw new IllegalArgumentException("Vorbis duration");
            long pcmBytes = maxDecodedFrames * channels * 2L;
            if (pcmBytes > MAX_PCM_BYTES) throw new IllegalArgumentException("Vorbis PCM size");
            return new Metadata(rate, channels, finalGranule, maxDecodedFrames, pcmBytes);
        }

        private void page() {
            int start = offset;
            if (eos || data.length - start < 27 || data[start] != 'O' || data[start + 1] != 'g'
                    || data[start + 2] != 'g' || data[start + 3] != 'S' || u8(start + 4) != 0)
                throw new IllegalArgumentException("Ogg page");
            int flags = u8(start + 5);
            if ((flags & ~7) != 0) throw new IllegalArgumentException("Ogg flags");
            long granule = littleLong(start + 6);
            if (granule < -1) throw new IllegalArgumentException("Ogg granule");
            int pageSerial = littleInt(start + 14);
            long sequence = Integer.toUnsignedLong(littleInt(start + 18));
            int segments = u8(start + 26), headerEnd = start + 27 + segments;
            if (headerEnd > data.length) throw new IllegalArgumentException("Ogg lacing");
            int bodyBytes = 0;
            for (int i = 0; i < segments; i++) bodyBytes += u8(start + 27 + i);
            int end = headerEnd + bodyBytes;
            if (end > data.length || checksum(start, end) != littleInt(start + 22))
                throw new IllegalArgumentException("Ogg checksum");

            if (!haveSerial) {
                if (flags != 2 || granule != 0 || sequence != 0)
                    throw new IllegalArgumentException("Ogg beginning");
                haveSerial = true;
                serial = pageSerial;
            } else {
                if (pageSerial != serial || sequence != expectedSequence || (flags & 2) != 0
                        || ((flags & 1) != 0) != (packetLength != 0))
                    throw new IllegalArgumentException("Ogg sequence");
            }
            expectedSequence = (sequence + 1) & 0xffff_ffffL;

            boolean completed = false;
            int body = headerEnd;
            for (int i = 0; i < segments; i++) {
                int bytes = u8(start + 27 + i);
                int copy = Math.min(bytes, packetPrefix.length - prefixLength);
                if (copy > 0) {
                    System.arraycopy(data, body, packetPrefix, prefixLength, copy);
                    prefixLength += copy;
                }
                packetLength += bytes;
                body += bytes;
                if (bytes < 255) {
                    finishPacket();
                    completed = true;
                }
            }
            if ((granule == -1) == completed || granule >= 0 && granule < lastGranule)
                throw new IllegalArgumentException("Ogg granule");
            if (granule >= 0) {
                if (packetNumber <= 3 && granule != 0)
                    throw new IllegalArgumentException("Vorbis granule");
                lastGranule = finalGranule = granule;
            }
            if ((flags & 4) != 0) {
                if (end != data.length || packetLength != 0 || packetNumber < 4 || granule < 1)
                    throw new IllegalArgumentException("Ogg ending");
                eos = true;
            }
            offset = end;
        }

        private void finishPacket() {
            if (packetNumber < 3) {
                int type = packetNumber == 0 ? 1 : packetNumber == 1 ? 3 : 5;
                if (packetLength < 7 || prefixLength < 7 || OggVorbis.u8(packetPrefix, 0) != type)
                    throw new IllegalArgumentException("Vorbis header");
                for (int i = 0; i < VORBIS.length; i++) if (packetPrefix[i + 1] != VORBIS[i])
                    throw new IllegalArgumentException("Vorbis header");
                if (packetNumber == 0) identification();
            } else {
                if (prefixLength < 1 || (OggVorbis.u8(packetPrefix, 0) & 1) != 0)
                    throw new IllegalArgumentException("Vorbis audio packet");
                audioPackets++;
            }
            packetNumber++;
            packetLength = prefixLength = 0;
        }

        private void identification() {
            if (packetLength != 30 || prefixLength != 30 || OggVorbis.littleInt(packetPrefix, 7) != 0)
                throw new IllegalArgumentException("Vorbis identification");
            channels = OggVorbis.u8(packetPrefix, 11);
            long sampleRate = Integer.toUnsignedLong(OggVorbis.littleInt(packetPrefix, 12));
            int blockSizes = OggVorbis.u8(packetPrefix, 28), small = blockSizes & 15, large = blockSizes >>> 4;
            if (sampleRate < MIN_RATE || sampleRate > MAX_RATE || channels < 1 || channels > MAX_CHANNELS
                    || small < 6 || large < small || large > 13 || OggVorbis.u8(packetPrefix, 29) != 1)
                throw new IllegalArgumentException("Vorbis bounds");
            rate = (int) sampleRate;
            // Adjacent Vorbis windows contribute at most half the largest declared block per packet.
            maxPacketFrames = 1 << (large - 1);
        }

        private int checksum(int start, int end) {
            int value = 0;
            for (int i = start; i < end; i++) {
                int next = i >= start + 22 && i < start + 26 ? 0 : u8(i);
                value = value << 8 ^ CRC[(value >>> 24 ^ next) & 255];
            }
            return value;
        }

        private int u8(int index) { return data[index] & 255; }
        private int littleInt(int index) { return OggVorbis.littleInt(data, index); }
        private long littleLong(int index) {
            long value = 0;
            for (int i = 7; i >= 0; i--) value = value << 8 | u8(index + i);
            return value;
        }
    }

    private static int u8(byte[] data, int index) { return data[index] & 255; }
    private static int littleInt(byte[] data, int index) {
        return u8(data, index) | u8(data, index + 1) << 8 | u8(data, index + 2) << 16 | u8(data, index + 3) << 24;
    }
    private static int[] crcTable() {
        int[] table = new int[256];
        for (int i = 0; i < table.length; i++) {
            int value = i << 24;
            for (int bit = 0; bit < 8; bit++) value = value << 1 ^ ((value & 0x8000_0000) != 0 ? 0x04c1_1db7 : 0);
            table[i] = value;
        }
        return table;
    }
}
