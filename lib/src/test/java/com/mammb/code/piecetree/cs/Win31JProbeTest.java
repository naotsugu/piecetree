package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Win31JProbeTest {

    private static final Charset WIN31J = Charset.forName("windows-31j");

    @Test
    void acceptsJapanese() {
        var probe = new Win31JProbe();
        assertTrue(feed(probe, "abcdefgこんにちは、世界。①髙\n".getBytes(WIN31J)));
        assertTrue(probe.confidence() > 0.8);
    }

    @Test
    void rejectsUtf8Japanese() {
        var probe = new Win31JProbe();
        boolean viable = feed(probe, "こんにちは世界".getBytes(StandardCharsets.UTF_8));
        assertTrue(!viable || probe.confidence() < 0.6);
    }

    @Test
    void recordsMissOffsets() {
        var probe = new Win31JProbe(8);
        // Broken pair at 0, then a truncated lead byte at the end
        assertTrue(feed(probe, new byte[] {(byte) 0x82, '\n', 'a', (byte) 0x82}));
        assertEquals(List.of(0L, 3L), probe.missOffsets());
    }

    @Test
    void prefersUtf8ForAscii() {
        var utf8 = new Utf8Probe();
        var win = new Win31JProbe();
        for (long word : new long[] {0x4142434445464748L, 0x494A4B4C4D4E4F0AL}) {
            utf8.feed(word, -1);
            win.feed(word, -1);
        }
        assertTrue(utf8.confidence() > win.confidence());
    }

    // Feeds whole words, then the remaining bytes, then finishes
    private static boolean feed(Win31JProbe probe, byte[] data) {
        var buffer = ByteBuffer.wrap(data);
        int i = 0;
        for (; i + 8 <= data.length; i += 8) probe.feed(buffer.getLong(i), i);
        for (; i < data.length; i++) probe.accept(data[i] & 0xFF, i);
        return probe.finish();
    }
}
