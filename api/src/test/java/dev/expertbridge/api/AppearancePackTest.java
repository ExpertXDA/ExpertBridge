package dev.expertbridge.api;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class AppearancePackTest {
    private static final int HEADER = 41;
    private static final int CHUNK = 28 * 1024;
    private static final int LENGTH_OFFSET = 33;
    private static final int POSITION_OFFSET = 37;

    private static byte[] data(int size) {
        var bytes = new byte[size];
        new Random(4556).nextBytes(bytes);
        return bytes;
    }

    @Test void orderedTransfersAtEveryBoundaryOnlyPublishCompleteContent() {
        assertEquals(2 * 1024 * 1024, AppearancePack.MAX_BYTES);
        assertEquals(HEADER + CHUNK, AppearancePack.MAX_FRAME);
        for (int length : new int[]{1, CHUNK - 1, CHUNK, CHUNK + 1, CHUNK * 2, AppearancePack.MAX_BYTES}) {
            var source = data(length);
            var expected = source.clone();
            var pack = new AppearancePack(source);
            Arrays.fill(source, (byte) 0);
            var frames = pack.frames();
            assertEquals((length + CHUNK - 1) / CHUNK, frames.size());
            var receiver = new AppearancePack.Receiver();
            for (int i = 0; i < frames.size(); i++) {
                var frame = frames.get(i);
                var header = ByteBuffer.wrap(frame);
                assertEquals(1, header.get());
                assertEquals(length, header.getInt(LENGTH_OFFSET));
                assertEquals(i * CHUNK, header.getInt(POSITION_OFFSET));
                assertEquals(HEADER + Math.min(CHUNK, length - i * CHUNK), frame.length);
                var result = receiver.accept(frame);
                if (i + 1 < frames.size()) assertTrue(result.isEmpty());
                else {
                    var completed = result.orElseThrow();
                    assertArrayEquals(expected, completed);
                    assertTrue(pack.acknowledged(AppearancePack.ready(completed)));
                }
            }
            assertThrows(IllegalArgumentException.class, () -> receiver.accept(frames.getFirst()));
        }
    }

    @Test void requestAndAcknowledgementAreDistinctAndBoundToTheAcceptedPack() {
        var source = data(CHUNK + 1);
        var pack = new AppearancePack(source);
        byte[] request = AppearancePack.request();
        byte[] ack = AppearancePack.ready(source);
        assertArrayEquals(new byte[]{1}, request);
        assertTrue(AppearancePack.requested(request));
        assertFalse(AppearancePack.requested(new byte[]{2}));
        assertFalse(AppearancePack.requested(new byte[]{1, 0}));
        assertFalse(AppearancePack.requested(ack));
        assertFalse(pack.acknowledged(request));
        assertFalse(pack.acknowledged(Arrays.copyOf(ack, 32)));
        assertFalse(pack.acknowledged(Arrays.copyOf(ack, 34)));
        source[0] ^= 1;
        assertFalse(pack.acknowledged(AppearancePack.ready(source)));
        ack[0] = 1;
        assertFalse(pack.acknowledged(ack));
        assertTrue(pack.acknowledged(AppearancePack.ready(data(CHUNK + 1))));
    }

    @Test void wrongLengthsVersionsAndOffsetsAbortEvenIfFollowedByAValidFrame() {
        assertThrows(IllegalArgumentException.class, () -> new AppearancePack(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new AppearancePack(new byte[AppearancePack.MAX_BYTES + 1]));
        var frame = new AppearancePack(data(CHUNK + 5)).frames().getFirst();
        for (int size : new int[]{0, 1, HEADER, HEADER + 1, frame.length - 1, AppearancePack.MAX_FRAME + 1})
            rejectsThenStaysClosed(new AppearancePack.Receiver(), Arrays.copyOf(frame, size), frame);
        for (int total : new int[]{Integer.MIN_VALUE, -1, 0, AppearancePack.MAX_BYTES + 1, Integer.MAX_VALUE})
            rejectsThenStaysClosed(new AppearancePack.Receiver(), withInt(frame, LENGTH_OFFSET, total), frame);
        for (int position : new int[]{Integer.MIN_VALUE, -1, 1, CHUNK, Integer.MAX_VALUE})
            rejectsThenStaysClosed(new AppearancePack.Receiver(), withInt(frame, POSITION_OFFSET, position), frame);
        var wrongVersion = frame.clone();
        wrongVersion[0] = 2;
        rejectsThenStaysClosed(new AppearancePack.Receiver(), wrongVersion, frame);
    }

    @Test void interruptedTransferCannotResumeInAnotherSession() {
        var bytes = data(CHUNK * 2 + 7);
        var frames = new AppearancePack(bytes).frames();
        var abandoned = new AppearancePack.Receiver();
        assertTrue(abandoned.accept(frames.getFirst()).isEmpty());
        rejectsThenStaysClosed(new AppearancePack.Receiver(), frames.get(1), frames.getFirst());
        var retry = new AppearancePack.Receiver();
        assertTrue(retry.accept(frames.getFirst()).isEmpty());
        assertTrue(retry.accept(frames.get(1)).isEmpty());
        assertArrayEquals(bytes, retry.accept(frames.getLast()).orElseThrow());
    }

    @Test void duplicateMissingOrReorderedFramesAbortTheWholeTransfer() {
        var frames = new AppearancePack(data(3 * CHUNK + 2)).frames();
        for (int badIndex : new int[]{0, 2, 3}) {
            var receiver = new AppearancePack.Receiver();
            assertTrue(receiver.accept(frames.getFirst()).isEmpty());
            rejectsThenStaysClosed(receiver, frames.get(badIndex), frames.get(1));
        }
    }

    @Test void changedTotalOrAFrameFromAnotherPackIsRejectedBeforeCompletion() {
        var data = data(3 * CHUNK + 1);
        var original = new AppearancePack(data).frames();
        data[data.length - 1] ^= 1;
        var different = new AppearancePack(data).frames();
        for (var bad : new byte[][]{different.get(1), withInt(original.get(1), LENGTH_OFFSET, data.length + 1)}) {
            var receiver = new AppearancePack.Receiver();
            assertTrue(receiver.accept(original.getFirst()).isEmpty());
            rejectsThenStaysClosed(receiver, bad, original.get(1));
        }
    }

    @Test void modifiedContentIsNeverPublishedAndCannotBeRepairedByResendingTheTail() {
        var frames = new AppearancePack(data(CHUNK + 10)).frames();
        var first = frames.getFirst().clone();
        first[HEADER + 7] ^= 1;
        var receiver = new AppearancePack.Receiver();
        assertTrue(receiver.accept(first).isEmpty());
        rejectsThenStaysClosed(receiver, frames.getLast(), frames.getLast());

        var tail = frames.getLast().clone();
        tail[HEADER] ^= 1;
        var another = new AppearancePack.Receiver();
        assertTrue(another.accept(frames.getFirst()).isEmpty());
        rejectsThenStaysClosed(another, tail, frames.getLast());
    }

    private static byte[] withInt(byte[] original, int offset, int replacement) {
        return ByteBuffer.wrap(original.clone()).putInt(offset, replacement).array();
    }

    private static void rejectsThenStaysClosed(AppearancePack.Receiver receiver, byte[] bad, byte[] valid) {
        assertThrows(IllegalArgumentException.class, () -> receiver.accept(bad));
        assertThrows(IllegalArgumentException.class, () -> receiver.accept(valid));
    }
}
