package dev.expertbridge.core;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OggVorbisTest {
    private static final int SERIAL = 0x1234abcd;

    @Test void acceptsBoundedMonoAndStereoStreams() {
        var mono = OggVorbis.inspect(ogg(48_000, 1, 48_000));
        assertEquals(new OggVorbis.Metadata(48_000, 1, 48_000, 49_152, 98_304), mono);
        var stereo = OggVorbis.inspect(ogg(44_100, 2, 88_200));
        assertEquals(new OggVorbis.Metadata(44_100, 2, 88_200, 90_112, 360_448), stereo);
    }

    @Test void rejectsDurationAndDecodedPcmExpansion() {
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(8_000, 1, 8_000L * 120 + 1)));
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(96_000, 2, OggVorbis.MAX_PCM_BYTES / 4 + 1)));
    }

    @Test void rejectsMalformedGranulesChecksumsAndChainedStreams() {
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(48_000, 1, -1)));
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(48_000, 1, 1, 1_500)));
        byte[] corrupt = ogg(48_000, 1, 48_000); corrupt[corrupt.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(corrupt));
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(concat(ogg(48_000, 1, 48_000), ogg(48_000, 1, 48_000))));
    }

    @Test void rejectsUnsafeIdentificationDimensions() {
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(7_999, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> OggVorbis.inspect(ogg(48_000, 3, 1)));
    }

    private static byte[] ogg(int rate, int channels, long frames) {
        long packets = Math.max(1, (frames + 4_095) / 4_096);
        return ogg(rate, channels, frames, (int) packets);
    }

    private static byte[] ogg(int rate, int channels, long frames, int audioPackets) {
        ByteBuffer identification = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        identification.put((byte) 1).put("vorbis".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        identification.putInt(0).put((byte) channels).putInt(rate).putInt(0).putInt(0).putInt(0);
        identification.put((byte) 0xb8).put((byte) 1);
        byte[] comment = {3, 'v', 'o', 'r', 'b', 'i', 's'};
        byte[] setup = {5, 'v', 'o', 'r', 'b', 'i', 's'};
        var pages = new ArrayList<byte[]>();
        pages.add(page(2, 0, 0, identification.array()));
        pages.add(page(0, 0, 1, comment, setup));
        int remaining = audioPackets, sequence = 2, completed = 0;
        while (remaining > 0) {
            int count = Math.min(250, remaining);
            byte[][] packets = new byte[count][];
            Arrays.setAll(packets, ignored -> new byte[]{0});
            remaining -= count;
            completed += count;
            long granule = remaining == 0 ? frames : Math.min(frames, completed * 4_096L);
            pages.add(page(remaining == 0 ? 4 : 0, granule, sequence++, packets));
        }
        return concat(pages.toArray(byte[][]::new));
    }

    private static byte[] page(int flags, long granule, int sequence, byte[]... packets) {
        var lacing = new ByteArrayOutputStream();
        var body = new ByteArrayOutputStream();
        for (byte[] packet : packets) {
            int remaining = packet.length;
            while (remaining >= 255) { lacing.write(255); remaining -= 255; }
            lacing.write(remaining);
            body.writeBytes(packet);
        }
        byte[] segments = lacing.toByteArray(), payload = body.toByteArray();
        ByteBuffer page = ByteBuffer.allocate(27 + segments.length + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        page.put((byte) 'O').put((byte) 'g').put((byte) 'g').put((byte) 'S').put((byte) 0).put((byte) flags);
        page.putLong(granule).putInt(SERIAL).putInt(sequence).putInt(0).put((byte) segments.length).put(segments).put(payload);
        byte[] encoded = page.array();
        ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN).putInt(22, checksum(encoded));
        return encoded;
    }

    private static int checksum(byte[] data) {
        int value = 0;
        for (byte datum : data) {
            value ^= (datum & 255) << 24;
            for (int bit = 0; bit < 8; bit++) value = value << 1 ^ ((value & 0x8000_0000) != 0 ? 0x04c1_1db7 : 0);
        }
        return value;
    }

    private static byte[] concat(byte[]... parts) {
        var output = new ByteArrayOutputStream();
        for (byte[] part : parts) output.writeBytes(part);
        return output.toByteArray();
    }
}
