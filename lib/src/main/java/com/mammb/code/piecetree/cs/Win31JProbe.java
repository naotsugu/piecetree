package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/// Windows-31J (MS932) probe.
public final class Win31JProbe implements CharsetProbe {

    // Valid codes, taken from the JDK decoder so that misses match actual decoding.
    // Single bytes use index 0x00..0xFF, double bytes use (lead << 8 | trail).
    private static final BitSet VALID = validCodes();

    private final int missLimit;
    private List<Long> misses;
    private long lastOffset = -1;

    // Pending lead byte, or 0
    private int lead;
    private long leadOffset;

    private boolean viable = true;
    private long chars;
    private long controls;
    private long nonAscii;
    private double score;

    public Win31JProbe() {
        this(0);
    }

    public Win31JProbe(int missLimit) {
        if (missLimit < 0)
            throw new IllegalArgumentException("missLimit: " + missLimit);
        this.missLimit = missLimit;
    }

    @Override
    public boolean feed(long word, long offset) {
        if (!viable) return false;
        if (offset >= 0 && lastOffset >= 0 && offset != lastOffset + 8) lead = 0;
        lastOffset = offset;

        // Fast path: eight printable ASCII bytes
        if (lead == 0 && (word & 0x8080808080808080L) == 0
            && ((word - 0x2020202020202020L) & 0x8080808080808080L) == 0) {
            chars += 8;
            return true;
        }
        for (int i = 0; i < 8; i++) {
            int b = (int) (word >>> (56 - 8 * i)) & 0xFF;
            if (!accept(b, (offset < 0) ? -1 : offset + i)) return false;
        }
        return true;
    }

    /// Accepts a single byte. Also used for trailing bytes that do not fill a word.
    public boolean accept(int b, long offset) {
        if (!viable) return false;
        if (lead != 0) {
            int first = lead;
            lead = 0;
            if (VALID.get(first << 8 | b)) {
                add(weight(first));
                return true;
            }
            if (!miss(leadOffset)) return false;
            // An ASCII byte is not swallowed by a broken pair
            if (b >= 0x80) return true;
        }
        if (isLead(b)) {
            lead = b;
            leadOffset = offset;
            return true;
        }
        if (!VALID.get(b)) return miss(offset);
        if (b < 0x80) {
            chars++;
            if (b < 0x20 && b != '\t' && b != '\n' && b != '\r' && b != '\f' && b != 0x1B) controls++;
        } else {
            // Half-width kana (0xA1..0xDF) is weak evidence
            add(b >= 0xA1 && (b <= 0xDF) ? 0.2 : 0.0);
        }
        return true;
    }

    /// Call once at the end of the stream to detect a dangling high surrogate.
    public boolean finish() {
        if (viable && lead != 0) {
            lead = 0;
            return miss(leadOffset);
        }
        return viable;
    }

    @Override
    public double confidence() {
        int missCount = (misses == null) ? 0 : misses.size();
        long total = chars + missCount;
        if (!viable || total == 0) return 0.0;
        double text = (double) (chars - controls) / total;
        // Slightly below UTF-8 so that pure ASCII resolves to UTF-8
        double result = 0.4;
        if (nonAscii > 0) {
            double evidence = 0.4 + 0.6 * (1 - Math.pow(0.5, nonAscii));
            result = evidence * score / (nonAscii + missCount);
        }
        return result * text * text;
    }

    @Override
    public List<Long> missOffsets() {
        return (misses == null) ? List.of() : List.copyOf(misses);
    }

    private void add(double weight) {
        chars++;
        nonAscii++;
        score += weight;
    }

    private static double weight(int lead) {
        // Punctuation, full-width forms, hiragana and katakana
        if (lead >= 0x81 && lead <= 0x83) return 1.0;
        // JIS kanji
        if ((lead >= 0x88 && lead <= 0x9F) || (lead >= 0xE0 && lead <= 0xEA)) return 0.7;
        // User-defined area
        if (lead >= 0xF0 && lead <= 0xF9) return 0.0;
        return 0.4;
    }

    private static boolean isLead(int b) {
        return (b >= 0x81 && b <= 0x9F) || (b >= 0xE0 && b <= 0xFC);
    }

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }

    private static BitSet validCodes() {
        var decoder = Charset.forName("windows-31j").newDecoder();
        var valid = new BitSet(0x10000);
        for (int code = 0; code < 0x10000; code++) {
            int high = code >>> 8;
            if (code > 0xFF && !isLead(high)) continue;
            if (code <= 0xFF && isLead(code)) continue;
            byte[] bytes = (code > 0xFF)
                ? new byte[] { (byte) high, (byte) code }
                : new byte[] { (byte) code };
            try {
                decoder.decode(ByteBuffer.wrap(bytes));
                valid.set(code);
            } catch (CharacterCodingException e) {
                // Undecodable
            }
        }
        return valid;
    }

}
