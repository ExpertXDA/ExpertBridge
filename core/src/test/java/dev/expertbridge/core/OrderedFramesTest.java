package dev.expertbridge.core;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class OrderedFramesTest {
    private InternalWire.Frame frame(long seq) { return new InternalWire.Frame(6, UUID.randomUUID(), UUID.randomUUID(), seq, new byte[]{1}); }
    @Test void reordersAuthenticatedFramesAndRejectsDuplicates() {
        var b = new OrderedFrames();
        assertEquals(List.of(1L), b.offer(frame(1), 0).stream().map(InternalWire.Frame::sequence).toList());
        assertTrue(b.offer(frame(3), 1).isEmpty());
        assertTrue(b.offer(frame(3), 2).isEmpty());
        assertEquals(List.of(2L,3L), b.offer(frame(2), 3).stream().map(InternalWire.Frame::sequence).toList());
        assertTrue(b.offer(frame(2), 4).isEmpty()); assertFalse(b.takeGap());
    }
    @Test void timeoutSkipsGapOnceAndRejectsLateReplay() {
        var b = new OrderedFrames(); b.offer(frame(1), 0); b.offer(frame(3), 10);
        assertTrue(b.expire(1509).isEmpty());
        assertEquals(List.of(3L), b.expire(1510).stream().map(InternalWire.Frame::sequence).toList());
        assertTrue(b.takeGap()); assertFalse(b.takeGap()); assertTrue(b.offer(frame(2), 1511).isEmpty());
    }
    @Test void expectedFrameStillAcceptedWhenBufferFull() {
        var b = new OrderedFrames(); for (int i=2;i<=129;i++) assertTrue(b.offer(frame(i), i).isEmpty());
        assertEquals(129, b.offer(frame(1), 200).size()); assertFalse(b.takeGap());
    }
}
