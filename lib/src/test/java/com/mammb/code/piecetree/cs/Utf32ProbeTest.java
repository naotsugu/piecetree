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
        assertFalse(new Utf32Probe(true).feed(be(0x0000D800_00000041L), 0, MORE));
        assertFalse(new Utf32Probe(true).feed(be(0x00000041_00110000L), 0, MORE));
        assertTrue(new Utf32Probe(true).feed(be(0x0010FFFD_00000041L), 0, MORE));
    }

    @Test
    void doesNotRecordByDefault() {
        var probe = new Utf32Probe(true);
        assertFalse(probe.feed(be(0x00000041_00110000L), 0, MORE));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void recordsMissesUpToLimit() {
        var probe = new Utf32Probe(true, 2);
        assertTrue(probe.feed(be(0x00000041_00110000L), 0, MORE));
        assertFalse(probe.feed(be(0x00000042_0000D800L), 8, MORE));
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
        assertTrue(probe.feed(be(0x0000_00000041_0000L), 2, MORE));
        assertTrue(probe.feed(be(0x00000042_00000043L), 800, MORE));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void reportsIncompleteUnitAtEnd() {
        var probe = new Utf32Probe(true, 2);
        assertTrue(probe.feed(be(0x0000004100000000L), 0, 6));
        assertEquals(List.of(4L), probe.missOffsets());
    }

    @Test
    void rejectsNegativeArguments() {
        var probe = new Utf32Probe(true);
        assertThrows(IllegalArgumentException.class, () -> probe.feed(0, -1, 8));
        assertThrows(IllegalArgumentException.class, () -> probe.feed(0, 0, -1));
    }

    // Total size large enough that more bytes always follow
    private static final long MORE = Long.MAX_VALUE;

    // Writes the bytes of a big-endian literal in stream order: the first byte
    // (the most significant one of the literal) becomes the least significant byte
    private static long be(long literal) {
        return Long.reverseBytes(literal);
    }

    // Feeds eight bytes at a time; the first byte of each word is the least significant one
    private static boolean feed(CharsetProbe probe, byte[] data, long offset) {
        boolean viable = true;
        long total = offset + data.length;
        for (int i = 0; i < data.length; i += 8) {
            int rest = Math.min(8, data.length - i);
            long word = 0;
            for (int k = 0; k < rest; k++) word |= (data[i + k] & 0xFFL) << (8 * k);
            viable = probe.feed(word, offset + i, total);
        }
        return viable;
    }
}
