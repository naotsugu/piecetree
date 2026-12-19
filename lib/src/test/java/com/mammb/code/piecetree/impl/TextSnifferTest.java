package com.mammb.code.piecetree.impl;

import com.mammb.code.piecetree.impl.TextFormat;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TextSnifferTest {

    // ---- sniffBom ----

    @Test
    void bomShorterThanTwoBytesIsEmpty() {
        assertTrue(TextSniffer.sniffBom(seg(new byte[0])).isEmpty());
        assertTrue(TextSniffer.sniffBom(seg(bytes(0xEF))).isEmpty());
    }

    @Test
    void utf8Bom() {
        byte[] bom = bytes(0xEF, 0xBB, 0xBF);
        // exactly 3 bytes (fallback path)
        assertFormat(TextSniffer.sniffBom(seg(bom)), StandardCharsets.UTF_8, 1, bom);
        // with a following byte (4-byte path)
        assertFormat(TextSniffer.sniffBom(seg(concat(bom, bytes('a')))), StandardCharsets.UTF_8, 1, bom);
    }

    @Test
    void utf16BeBom() {
        byte[] bom = bytes(0xFE, 0xFF);
        assertFormat(TextSniffer.sniffBom(seg(bom)), StandardCharsets.UTF_16BE, 2, bom);
        assertFormat(TextSniffer.sniffBom(seg(bytes(0xFE, 0xFF, 0x41))), StandardCharsets.UTF_16BE, 2, bom);
        assertFormat(TextSniffer.sniffBom(seg(bytes(0xFE, 0xFF, 0x00, 0x41))), StandardCharsets.UTF_16BE, 2, bom);
    }

    @Test
    void utf16LeBom() {
        byte[] bom = bytes(0xFF, 0xFE);
        assertFormat(TextSniffer.sniffBom(seg(bom)), StandardCharsets.UTF_16LE, 2, bom);
        assertFormat(TextSniffer.sniffBom(seg(bytes(0xFF, 0xFE, 0x41))), StandardCharsets.UTF_16LE, 2, bom);
        assertFormat(TextSniffer.sniffBom(seg(bytes(0xFF, 0xFE, 0x41, 0x00))), StandardCharsets.UTF_16LE, 2, bom);
    }

    @Test
    void utf32BeBom() {
        byte[] bom = bytes(0x00, 0x00, 0xFE, 0xFF);
        assertFormat(TextSniffer.sniffBom(seg(bom)), StandardCharsets.UTF_32BE, 4, bom);
        assertFormat(TextSniffer.sniffBom(seg(concat(bom, bytes(0, 0, 0, 'a')))), StandardCharsets.UTF_32BE, 4, bom);
    }

    @Test
    void utf32LeBom() {
        byte[] bom = bytes(0xFF, 0xFE, 0x00, 0x00);
        assertFormat(TextSniffer.sniffBom(seg(bom)), StandardCharsets.UTF_32LE, 4, bom);
    }

    @Test
    void utf32LeBomIsPreferredOverUtf16LeWithNul() {
        // FF FE 00 00 is ambiguous; UTF-32LE wins by design
        byte[] data = bytes(0xFF, 0xFE, 0x00, 0x00, 0x41, 0x00, 0x00, 0x00);
        assertFormat(TextSniffer.sniffBom(seg(data)), StandardCharsets.UTF_32LE, 4, bytes(0xFF, 0xFE, 0x00, 0x00));
    }

    @Test
    void gb18030Bom() {
        assumeTrue(Charset.isSupported("GB18030"));
        byte[] bom = bytes(0x84, 0x31, 0x95, 0x33);
        assertFormat(TextSniffer.sniffBom(seg(bom)), Charset.forName("GB18030"), 1, bom);
    }

    @Test
    void nonBomInputsAreEmpty() {
        assertTrue(TextSniffer.sniffBom(seg(bytes('a', 'b'))).isEmpty());
        assertTrue(TextSniffer.sniffBom(seg(bytes('a', 'b', 'c'))).isEmpty());
        assertTrue(TextSniffer.sniffBom(seg(bytes(0, 0, 0, 'a'))).isEmpty());
        assertTrue(TextSniffer.sniffBom(seg("hello".getBytes(StandardCharsets.UTF_8))).isEmpty());
        // 0xEF 0xBB without 0xBF
        assertTrue(TextSniffer.sniffBom(seg(bytes(0xEF, 0xBB, 0x41, 0x42))).isEmpty());
    }

    // ---- sniffUtf32 ----

    private static final String ASCII16 = "Hello, world!!!!"; // 16 chars -> 64 bytes in UTF-32

    @Test
    void utf32LeWithoutBom() {
        byte[] data = ASCII16.getBytes(StandardCharsets.UTF_32LE);
        assertFormat(TextSniffer.sniffUtf32(seg(data)), StandardCharsets.UTF_32LE, 4, new byte[0]);
        assertFormat(TextSniffer.sniff(seg(data)), StandardCharsets.UTF_32LE, 4, new byte[0]);
    }

    @Test
    void utf32BeWithoutBom() {
        byte[] data = ASCII16.getBytes(StandardCharsets.UTF_32BE);
        assertFormat(TextSniffer.sniffUtf32(seg(data)), StandardCharsets.UTF_32BE, 4, new byte[0]);
        assertFormat(TextSniffer.sniff(seg(data)), StandardCharsets.UTF_32BE, 4, new byte[0]);
    }

    @Test
    void utf32JapaneseWithoutBom() {
        String text = "こんにちは世界テキスト";
        assertFormat(TextSniffer.sniffUtf32(seg(text.getBytes(StandardCharsets.UTF_32LE))),
            StandardCharsets.UTF_32LE, 4, new byte[0]);
        assertFormat(TextSniffer.sniffUtf32(seg(text.getBytes(StandardCharsets.UTF_32BE))),
            StandardCharsets.UTF_32BE, 4, new byte[0]);
    }

    @Test
    void utf32LeadingNewlinesOnly() {
        byte[] data = ("\n\n" + ASCII16.substring(0, 14)).getBytes(StandardCharsets.UTF_32LE);
        assertFormat(TextSniffer.sniffUtf32(seg(data)), StandardCharsets.UTF_32LE, 4, new byte[0]);
    }

    @Test
    void utf32TooShortIsEmpty() {
        byte[] data = "abc".getBytes(StandardCharsets.UTF_32LE); // 12 bytes
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
    }

    @Test
    void utf32UnalignedSmallInputIsEmpty() {
        byte[] data = concat(ASCII16.getBytes(StandardCharsets.UTF_32LE), bytes(0));
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
    }

    @Test
    void utf32LargeInputWithTruncatedTailIsDetected() {
        byte[] body = "a".repeat(20_000).getBytes(StandardCharsets.UTF_32LE); // 80,000 bytes
        byte[] data = concat(body, bytes(0x61)); // odd tail beyond the window
        assertTrue(data.length > TextSniffer.WINDOW);
        assertFormat(TextSniffer.sniffUtf32(seg(data)), StandardCharsets.UTF_32LE, 4, new byte[0]);
    }

    @Test
    void int32ArrayBinaryIsNotUtf32() {
        byte[] data = new byte[64];
        for (int i = 0; i < 16; i++) {
            data[i * 4] = (byte) (i + 1); // little-endian ints 1..16
        }
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
        assertTrue(TextSniffer.sniff(seg(data)).isEmpty());
    }

    @Test
    void utf32WithControlCharacterIsRejected() {
        byte[] data = ASCII16.getBytes(StandardCharsets.UTF_32LE);
        data[8] = 0x01; // replace the third char with U+0001
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
    }

    @Test
    void utf32SurrogateIsRejected() {
        byte[] data = ASCII16.getBytes(StandardCharsets.UTF_32LE);
        // U+D800 (little-endian) at the third code unit
        data[8] = 0x00;
        data[9] = (byte) 0xD8;
        data[10] = 0x00;
        data[11] = 0x00;
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
    }

    @Test
    void utf32FallsBackToLeWhenBeValidationFails() {
        // First word 00 00 01 00: BE = U+0100, LE = U+10000 (both plausible).
        // The following words are only valid as LE.
        byte[] data = concat(
            bytes(0x00, 0x00, 0x01, 0x00),
            "abc".getBytes(StandardCharsets.UTF_32LE));
        data = concat(data, "defg".getBytes(StandardCharsets.UTF_32LE)); // 4 + 12 + 16 = 32 bytes
        assertFormat(TextSniffer.sniffUtf32(seg(data)), StandardCharsets.UTF_32LE, 4, new byte[0]);
    }

    @Test
    void utf32TooManyNulsIsRejected() {
        byte[] data = new byte[64]; // all zero
        assertTrue(TextSniffer.sniffUtf32(seg(data)).isEmpty());
    }

    // ---- sniffUtf16 ----

    @Test
    void utf16LeAsciiWithoutBom() {
        byte[] data = "Hello, world".getBytes(StandardCharsets.UTF_16LE);
        assertFormat(TextSniffer.sniffUtf16(seg(data)), StandardCharsets.UTF_16LE, 2, new byte[0]);
        assertFormat(TextSniffer.sniff(seg(data)), StandardCharsets.UTF_16LE, 2, new byte[0]);
    }

    @Test
    void utf16BeAsciiWithoutBom() {
        byte[] data = "Hello, world".getBytes(StandardCharsets.UTF_16BE);
        assertFormat(TextSniffer.sniffUtf16(seg(data)), StandardCharsets.UTF_16BE, 2, new byte[0]);
        assertFormat(TextSniffer.sniff(seg(data)), StandardCharsets.UTF_16BE, 2, new byte[0]);
    }

    @Test
    void utf16TooShortIsEmpty() {
        assertTrue(TextSniffer.sniffUtf16(seg("abc".getBytes(StandardCharsets.UTF_16LE))).isEmpty()); // 6 bytes
    }

    @Test
    void utf16UnalignedSmallInputIsEmpty() {
        byte[] data = concat("Hello".getBytes(StandardCharsets.UTF_16LE), bytes(0)); // 11 bytes
        assertTrue(TextSniffer.sniffUtf16(seg(data)).isEmpty());
    }

    @Test
    void utf16LargeInputWithOddTailIsDetected() {
        byte[] body = "a".repeat(40_000).getBytes(StandardCharsets.UTF_16LE); // 80,000 bytes
        byte[] data = concat(body, bytes(0x61)); // odd tail beyond the window
        assertTrue(data.length > TextSniffer.WINDOW);
        assertFormat(TextSniffer.sniffUtf16(seg(data)), StandardCharsets.UTF_16LE, 2, new byte[0]);
    }

    @Test
    void utf16LeadingWhitespaceOnly() {
        byte[] data = ("  \n\n  Hello, world").getBytes(StandardCharsets.UTF_16LE);
        assertFormat(TextSniffer.sniffUtf16(seg(data)), StandardCharsets.UTF_16LE, 2, new byte[0]);
    }

    @Test
    void utf16JapaneseWithoutBomIsNotDetected() {
        // documented limitation: only ASCII-heavy UTF-16 is detected
        byte[] data = "こんにちは世界テキスト".getBytes(StandardCharsets.UTF_16LE);
        assertTrue(TextSniffer.sniffUtf16(seg(data)).isEmpty());
    }

    @Test
    void utf16WithManyNulLowBytesIsNotDetected() {
        // documented limitation: U+3000 has a NUL low byte, which pollutes the minor parity
        byte[] data = ("a".repeat(10) + "\u3000".repeat(10)).getBytes(StandardCharsets.UTF_16LE);
        assertTrue(TextSniffer.sniffUtf16(seg(data)).isEmpty());
    }

    @Test
    void plainUtf8IsNotDetected() {
        byte[] data = "Hello, world! こんにちは".getBytes(StandardCharsets.UTF_8);
        assertTrue(TextSniffer.sniff(seg(data)).isEmpty());
    }

    @Test
    void emptyInputIsEmpty() {
        assertTrue(TextSniffer.sniff(seg(new byte[0])).isEmpty());
    }

    // ---- windows-31j ----

    private static final Charset W31J = Charset.forName("windows-31j");

    @Test
    void windows31jWithKanaIsDetected() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "こんにちは、世界。ファイルを開く".getBytes(W31J);
        assertFormat(TextSniffer.sniffWindows31j(seg(data)), W31J, 1, new byte[0]);
        assertFormat(TextSniffer.sniff(seg(data)), W31J, 1, new byte[0]);
    }

    @Test
    void windows31jMixedWithAscii() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "int x = 0; // 初期化してファイルを開く\r\n".getBytes(W31J);
        assertFormat(TextSniffer.sniffWindows31j(seg(data)), W31J, 1, new byte[0]);
    }

    @Test
    void utf8JapaneseIsNotWindows31j() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "こんにちは、世界。ファイルを開く".getBytes(StandardCharsets.UTF_8);
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void eucJpIsNotWindows31j() {
        assumeTrue(Charset.isSupported("windows-31j") && Charset.isSupported("EUC-JP"));
        byte[] data = "こんにちは、世界。ファイルを開く".getBytes(Charset.forName("EUC-JP"));
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void asciiAndKanaFreeTextAreEmpty() {
        assumeTrue(Charset.isSupported("windows-31j"));
        assertTrue(TextSniffer.sniffWindows31j(seg("plain ascii text".getBytes(StandardCharsets.US_ASCII))).isEmpty());
        assertTrue(TextSniffer.sniffWindows31j(seg("初期化処理終了".getBytes(W31J))).isEmpty());
    }

    @Test
    void structuralViolationIsRejected() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "こんにちは、世界。ファイルを開く".getBytes(W31J);
        data[data.length - 1] = (byte) 0xFF; // invalid trail byte
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void loneLeadByteAtEndOfSmallInputIsRejected() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] body = "こんにちは、世界。".getBytes(W31J);
        byte[] data = concat(body, bytes(0x82));
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void windows1252CurlyQuotesAreNotWindows31j() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "“Hello” he said — “Goodbye” and “Thanks” too.".getBytes(Charset.forName("windows-1252"));
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void windows31jLargeInputWithSplitCharAtWindowEnd() {
        assumeTrue(Charset.isSupported("windows-31j"));
        // A leading ASCII byte shifts the pairs to odd offsets, so the window ends right after a lead byte.
        byte[] data = ("a" + "あいうえお".repeat(10_000)).getBytes(W31J);
        assertTrue(data.length > TextSniffer.WINDOW);
        assertFormat(TextSniffer.sniffWindows31j(seg(data)), W31J, 1, new byte[0]);
    }

    @Test
    void macRomanFrenchIsNotWindows31j() {
        assumeTrue(Charset.isSupported("windows-31j") && Charset.isSupported("x-MacRoman"));
        byte[] data = "École Élémentaire École Élémentaire".getBytes(Charset.forName("x-MacRoman"));
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    @Test
    void scatteredKanaWithoutRunIsEmpty() {
        assumeTrue(Charset.isSupported("windows-31j"));
        byte[] data = "東京の天気は大阪の人口と京都の寺".getBytes(W31J);
        assertTrue(TextSniffer.sniffWindows31j(seg(data)).isEmpty());
    }

    // ---- helpers ----

    private static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            b[i] = (byte) values[i];
        }
        return b;
    }

    private static MemorySegment seg(byte[] b) {
        return MemorySegment.ofArray(b);
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    private static void assertFormat(Optional<TextFormat> actual, Charset charset, int asciiUnit, byte[] bom) {
        assertTrue(actual.isPresent(), "format should be detected");
        TextFormat f = actual.get();
        assertEquals(charset, f.charset());
        assertEquals(asciiUnit, f.asciiUnit());
        assertArrayEquals(bom, f.bom());
    }

}
