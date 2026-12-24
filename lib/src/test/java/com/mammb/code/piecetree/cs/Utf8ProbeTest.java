package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Utf8ProbeTest {

    @Test
    void acceptsMultiByteAcrossWords() {
        var probe = new Utf8Probe();
        assertTrue(feed(probe, "abcdefg€日本語😀\n".getBytes(StandardCharsets.UTF_8)));
        assertTrue(probe.confidence() > 0.9);
    }

    @Test
    void rejectsInvalidSequences() {
        int[][] invalid = {{0xC0, 0xAF}, {0xE0, 0x80, 0x80}, {0xED, 0xA0, 0x80}, {0xF4, 0x90, 0x80, 0x80}, {0x80}, {0xE3, 0x81}};
        for (int[] bytes : invalid) {
            var data = new byte[bytes.length];
            for (int i = 0; i < bytes.length; i++) data[i] = (byte) bytes[i];
            assertFalse(feed(new Utf8Probe(), data));
        }
    }

    @Test
    void recordsLeadByteOffset() {
        var probe = new Utf8Probe(8);
        // Truncated sequence at 7, followed by a valid ASCII byte
        assertTrue(feed(probe, new byte[] {'a', 'b', 'c', 'd', 'e', 'f', 'g', (byte) 0xE3, (byte) 0x81, 'h'}));
        assertEquals(List.of(7L), probe.missOffsets());
    }

    @Test
    void handlesBom() {
        var probe = new Utf8Probe();
        assertTrue(feed(probe, "\uFEFFhello".getBytes(StandardCharsets.UTF_8)));
        assertEquals(1.0, probe.confidence());
    }

    // Feeds whole words, then the remaining bytes
    private static boolean feed(CharsetProbe probe, byte[] data) {
        boolean viable = true;
        int i = 0;
        for (; i + 8 <= data.length; i += 8) {
            long word = ByteBuffer.wrap(data).getLong(i);
            viable = probe.feed(word, 8, i, i + 8 >= data.length);
        }
        int rest = data.length - i;
        if (rest > 0) {
            long word = 0;
            for (int k = 0; k < rest; k++) word |= (data[i + k] & 0xFFL) << (56 - 8 * k);
            viable = probe.feed(word, rest, i, true);
        }
        return viable;
    }
}
