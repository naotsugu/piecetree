package com.mammb.code.piecetree.cs;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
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
        assertFalse(new Utf16Probe(true).feed(0xFFFE_4100_4200_4300L, 0));
        var probe = new Utf16Probe(true);
        assertTrue(probe.feed(0xFEFF_0041_0042_0043L, 0));
        assertEquals(1.0, probe.confidence());
    }

    @Test
    void joinsSurrogatePairSplitAcrossWords() {
        var probe = new Utf16Probe(true);
        assertTrue(probe.feed(0x0041_0042_0043_D83DL, 0));
        assertTrue(probe.feed(0xDE00_0041_0042_0043L, 8));
        assertTrue(probe.finish());
    }

    @Test
    void recordsLoneSurrogates() {
        var probe = new Utf16Probe(true, 8);
        assertTrue(probe.feed(0x0041_DC00_0042_D800L, 0));
        assertTrue(probe.feed(0x0043_0044_0045_D800L, 8));
        assertTrue(probe.finish());
        assertEquals(List.of(2L, 6L, 14L), probe.missOffsets());
    }

    @Test
    void rejectsLoneSurrogateByDefault() {
        var probe = new Utf16Probe(true);
        assertFalse(probe.feed(0x0041_DC00_0042_0043L, 0));
        assertEquals(List.of(), probe.missOffsets());
    }

    @Test
    void handlesOddStartOffset() {
        byte[] data = "ABCDEFGHIJKL".getBytes(StandardCharsets.UTF_16BE);
        ByteBuffer.wrap(data).putChar(8, '\uDC00');
        var probe = new Utf16Probe(true, 4);
        // Words start at 1 and 9, so the unit at 8 spans both
        assertTrue(feed(probe, Arrays.copyOfRange(data, 1, 17), 1));
        assertEquals(List.of(8L), probe.missOffsets());
    }

    // Feeds whole words only
    private static boolean feed(CharsetProbe probe, byte[] data, long offset) {
        var buffer = ByteBuffer.wrap(data);
        boolean viable = true;
        for (int i = 0; i + 8 <= data.length; i += 8) {
            viable = probe.feed(buffer.getLong(i), offset + i);
        }
        return viable;
    }
}
