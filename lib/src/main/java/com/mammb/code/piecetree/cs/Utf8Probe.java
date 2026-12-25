package com.mammb.code.piecetree.cs;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// UTF-8 probe (RFC 3629; CESU-8 is not supported).
public final class Utf8Probe implements CharsetProbe {

    private final int missLimit;
    private List<Long> misses;
    private long lastOffset = -1;

    // Remaining continuation bytes of the current sequence
    private int need;
    // Valid range of the next continuation byte
    private int min;
    private int max;
    private long leadOffset;

    private boolean viable = true;
    private boolean bom;
    private long chars;
    private long multiByte;
    private long controls;

    public Utf8Probe() {
        this(0);
    }

    public Utf8Probe(int missLimit) {
        if (missLimit < 0)
            throw new IllegalArgumentException("missLimit: " + missLimit);
        this.missLimit = missLimit;
    }

    @Override
    public boolean feed(long word, long offset, long totalSize) {
        if (offset < 0 || totalSize < 0) {
            throw new IllegalArgumentException("offset: " + offset + ", totalSize: " + totalSize);
        }
        if (!viable) return false;
        int length = Math.clamp(totalSize - offset, 0, 8);
        // A pending sequence cannot continue into an unrelated chunk
        if (offset >= 0 && lastOffset >= 0 && offset != lastOffset + 8) need = 0;
        lastOffset = offset;
        if (offset == 0 && length >= 3 && (word >>> 40) == 0xEFBBBFL) bom = true;

        // Fast path: eight printable ASCII bytes
        if (length == 8 && need == 0 && (word & 0x8080808080808080L) == 0
            && ((word - 0x2020202020202020L) & 0x8080808080808080L) == 0) {
            chars += 8;
            return true;
        }
        for (int i = 0; i < length; i++) {
            int b = (int) (word >>> (56 - 8 * i)) & 0xFF;
            if (!accept(b, offset < 0 ? -1 : offset + i)) return false;
        }
        if (offset + 8 >= totalSize && need > 0) {
            // Truncated sequence at the end of the stream
            need = 0;
            return miss(leadOffset);
        }
        return true;
    }

    /// Accepts a single byte.
    private boolean accept(int b, long offset) {
        if (!viable) return false;
        if (need > 0) {
            if (b >= min && b <= max) {
                min = 0x80;
                max = 0xBF;
                if (--need == 0) {
                    chars++;
                    multiByte++;
                }
                return true;
            }
            // Truncated sequence: report it, then reprocess this byte
            need = 0;
            if (!miss(leadOffset)) return false;
        }
        if (b < 0x80) {
            chars++;
            if (b < 0x20 && b != '\t' && b != '\n' && b != '\r' && b != '\f' && b != 0x1B) controls++;
            return true;
        }
        if (b < 0xC2 || b > 0xF4) return miss(offset);
        leadOffset = offset;
        need = b < 0xE0 ? 1 : b < 0xF0 ? 2 : 3;
        // Exclude overlong forms, surrogates and values above U+10FFFF
        min = b == 0xE0 ? 0xA0 : b == 0xF0 ? 0x90 : 0x80;
        max = b == 0xED ? 0x9F : b == 0xF4 ? 0x8F : 0xBF;
        return true;
    }

    /// Returns 1.0 for a BOM without misses. Otherwise, the score is the product of:
    ///
    /// - evidence: 0.5 for ASCII only, approaching 1.0 as valid multibyte sequences accumulate
    /// - validity: the share of multibyte sequences among sequences plus recorded misses
    /// - text: the squared share of non-control characters
    @Override
    public double confidence() {
        int missCount = misses == null ? 0 : misses.size();
        long total = chars + missCount;
        if (!viable || total == 0) return 0.0;
        if (bom && missCount == 0) return 1.0;
        double text = (double) (chars - controls) / total;
        // Pure ASCII is ambiguous; each valid multi-byte sequence is strong evidence
        double evidence = 0.5 + 0.5 * (1 - Math.pow(0.5, multiByte));
        double validity = missCount == 0 ? 1.0 : (double) multiByte / (multiByte + missCount);
        return evidence * validity * text * text;
    }

    @Override
    public List<Long> missOffsets() {
        return misses == null ? List.of() : List.copyOf(misses);
    }

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }
}
