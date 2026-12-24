package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Utf16ProbeTest {

    private static final String TEXT = "Hello, world\nこんにちは世界😀\n".repeat(8);

    @Test
    void prefersCorrectByteOrder() {
        byte[] data = TEXT.getBytes(StandardCharsets.UTF_16LE);
        var le = new Utf16Probe(false);
        var be = new Utf16Probe(true);
        feed(le, data, 0);
        feed(be, data, 0);
        assertTrue(le.confidence() > 0.8);
        assertTrue(le.confidence() > be.confidence() + 0.3);
    }

    @Test
    void givesLowConfidenceToEightBitText() {
        for (var charset : List.of(StandardCharsets.UTF_8, Charset.forName("windows-31j"))) {
            var probe = new Utf16Probe(true);
            feed(probe, TEXT.getBytes(charset), 0);
            assertTrue(probe.confidence() < 0.3, charset.name());
        }
    }

    @Test
    void handlesBom() {
        assertFalse(new Utf16Probe(true).feed(0xFFFE_4100_4200_4300L, 8, 0, false));
        var probe = new Utf16Probe(true);
        assertTrue(probe.feed(0xFEFF_0041_0042_0043L, 8, 0, false));
        assertEquals(1.0, probe.confidence());
    }

    @Test
    void joinsSurrogatePairSplitAcrossWords() {
        var probe = new Utf16Probe(true);
        assertTrue(probe.feed(0x0041_0042_0043_D83DL, 8, 0, false));
        assertTrue(probe.feed(0xDE00_0041_0042_0043L, 8, 8, true));
    }

    @Test
    void recordsLoneSurrogates() {
        var probe = new Utf16Probe(true, 8);
        assertTrue(probe.feed(0x0041_DC00_0042_D800L, 8, 0, false));
        assertTrue(probe.feed(0x0043_0044_0045_D800L, 8, 8, true));
        assertEquals(List.of(2L, 6L, 14L), probe.missOffsets());
    }

    @Test
    void rejectsLoneSurrogateByDefault() {
        var probe = new Utf16Probe(true);
        assertFalse(probe.feed(0x0041_DC00_0042_0043L, 8, 0, false));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void handlesOddStartOffset() {
        byte[] data = "ABCDEFGHIJKL".getBytes(StandardCharsets.UTF_16BE);
        ByteBuffer.wrap(data).putChar(8, '\uDC00');
        var probe = new Utf16Probe(true, 4);
        // Words start at 1 and 9, so the unit at 8 spans both; the data ends on a unit boundary
        assertTrue(feed(probe, Arrays.copyOfRange(data, 1, 16), 1));
        assertEquals(List.of(8L), probe.missOffsets());
    }

    @Test
    void reportsOddByteAtEnd() {
        var probe = new Utf16Probe(true, 2);
        assertTrue(probe.feed(0x0041_0000_0000_0000L, 3, 0, true));
        assertEquals(List.of(2L), probe.missOffsets());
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
