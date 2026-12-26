package com.mammb.code.piecetree.cs;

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
        assertTrue(feed(probe, "abcdefgこんにちは、世界。①\n".getBytes(WIN31J)));
        assertTrue(probe.confidence() > 0.8);
    }

    @Test
    void toleratesIsolatedRareCharacters() {
        // Level 2 kanji, IBM extension (HIGH LADDER) and the user-defined area
        for (String rare : List.of("\u5F0C", "\u9AD9", "\uE000")) {
            String text = "日本語の文章を読んでいます。\n".repeat(4) + rare + "終わり\n";
            assertTrue(feed(new Win31JProbe(), text.getBytes(WIN31J)), rare);
        }
    }

    @Test
    void eliminatesOnConsecutiveRareCharacters() {
        assertTrue(feed(new Win31JProbe(), "あ\u5F0C\u5F0Cい".getBytes(WIN31J)));
        assertFalse(feed(new Win31JProbe(), "あ\u5F0C\u9AD9\uE000い".getBytes(WIN31J)));
    }

    @Test
    void eliminatesWhenRareCharactersAreFrequent() {
        // One rare character in every seven, never consecutive
        String text = "日本語の文章\u5F0C".repeat(10);
        assertFalse(feed(new Win31JProbe(), text.getBytes(WIN31J)));
    }

    @Test
    void favorsHiraganaAndLevel1Kanji() {
        var prose = new Win31JProbe();
        feed(prose, "日本語の文章を読んでいます。\n".repeat(5).getBytes(WIN31J));
        var greek = new Win31JProbe();
        feed(greek, "αβγδεζηθ\n".repeat(5).getBytes(WIN31J));
        var katakana = new Win31JProbe();
        feed(katakana, "コンピュータ\n".repeat(5).getBytes(WIN31J));
        assertTrue(prose.confidence() > 0.8);
        assertTrue(greek.confidence() < 0.4);
        assertTrue(katakana.confidence() < prose.confidence());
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
        long[] words = {0x4142434445464748L, 0x494A4B4C4D4E4F0AL};
        for (int i = 0; i < words.length; i++) {
            utf8.feed(be(words[i]), i * 8L, 16);
            win.feed(be(words[i]), i * 8L, 16);
        }
        assertTrue(utf8.confidence() > win.confidence());
    }

    @Test
    void rejectsNegativeArguments() {
        var probe = new Win31JProbe();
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
    private static boolean feed(CharsetProbe probe, byte[] data) {
        boolean viable = true;
        long total = data.length;
        for (int i = 0; i < data.length; i += 8) {
            int rest = Math.min(8, data.length - i);
            long word = 0;
            for (int k = 0; k < rest; k++) word |= (data[i + k] & 0xFFL) << (8 * k);
            viable = probe.feed(word, i, total);
        }
        return viable;
    }
}
