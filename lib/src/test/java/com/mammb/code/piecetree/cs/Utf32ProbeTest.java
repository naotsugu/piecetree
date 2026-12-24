package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Utf32ProbeTest {

    private static final Charset BE = Charset.forName("UTF-32BE");
    private static final Charset LE = Charset.forName("UTF-32LE");

    @Test
    void detectsByteOrder() {
        byte[] data = "abc\n日本語😀".repeat(2).getBytes(LE);
        var le = new Utf32Probe(false);
        var be = new Utf32Probe(true);
        assertTrue(feed(le, data, 0));
        assertFalse(feed(be, data, 0));
        assertTrue(le.confidence() > 0.7);
        assertEquals(0.0, be.confidence());
    }

    @Test
    void bomGivesFullConfidence() {
        var probe = new Utf32Probe(true);
        assertTrue(feed(probe, "\uFEFFabc".getBytes(BE), 0));
        assertEquals(1.0, probe.confidence());
    }

    @Test
    void rejectsSurrogateAndOutOfRange() {
        assertFalse(new Utf32Probe(true).feed(0x0000D800_00000041L, 8, 0, false));
        assertFalse(new Utf32Probe(true).feed(0x00000041_00110000L, 8, 0, false));
        assertTrue(new Utf32Probe(true).feed(0x0010FFFD_00000041L, 8, 0, false));
    }

    @Test
    void doesNotRecordByDefault() {
        var probe = new Utf32Probe(true);
        assertFalse(probe.feed(0x00000041_00110000L, 8, 0, false));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void recordsMissesUpToLimit() {
        var probe = new Utf32Probe(true, 2);
        assertTrue(probe.feed(0x00000041_00110000L, 8, 0, false));
        assertFalse(probe.feed(0x00000042_0000D800L, 8, 8, false));
        assertEquals(List.of(4L, 12L), probe.missOffsets());
        assertEquals(0.0, probe.confidence());
    }

    @Test
    void recordsOffsetOfUnitSplitAcrossWords() {
        byte[] data = "ABCDEFGH".getBytes(BE);
        ByteBuffer.wrap(data).putInt(12, 0x00110000);
        var probe = new Utf32Probe(true, 4);
        // Words start at 5 and 13, so the unit at 12 spans both; the data ends on a unit boundary
        assertTrue(feed(probe, Arrays.copyOfRange(data, 5, 20), 5));
        assertEquals(List.of(12L), probe.missOffsets());
    }

    @Test
    void dropsPartialUnitOnDiscontinuity() {
        var probe = new Utf32Probe(true, 4);
        // Leaves two bytes pending
        assertTrue(probe.feed(0x0000_00000041_0000L, 8, 2, false));
        assertTrue(probe.feed(0x00000042_00000043L, 8, 800, false));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void reportsUnknownOffsetAsMinusOne() {
        var probe = new Utf32Probe(true, 1);
        assertFalse(probe.feed(0x00110000_00000041L, 8, -1, false));
        assertEquals(List.of(-1L), probe.missOffsets());
    }

    @Test
    void reportsIncompleteUnitAtEnd() {
        var probe = new Utf32Probe(true, 2);
        assertTrue(probe.feed(0x0000004100000000L, 6, 0, true));
        assertEquals(List.of(4L), probe.missOffsets());
    }

    // Feeds whole words, then the remaining bytes
    private static boolean feed(CharsetProbe probe, byte[] data, long offset) {
        boolean viable = true;
        int i = 0;
        for (; i + 8 <= data.length; i += 8) {
            long word = ByteBuffer.wrap(data).getLong(i);
            viable = probe.feed(word, 8, offset + i, i + 8 >= data.length);
        }
        int rest = data.length - i;
        if (rest > 0) {
            long word = 0;
            for (int k = 0; k < rest; k++) word |= (data[i + k] & 0xFFL) << (56 - 8 * k);
            viable = probe.feed(word, rest, offset + i, true);
        }
        return viable;
    }
}
