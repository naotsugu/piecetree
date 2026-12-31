package com.mammb.code.piecetree.cs;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// UTF-32 probe. Create one instance per byte order.
public final class Utf32Probe implements CharsetProbe {

    private final boolean bigEndian;
    private long lastOffset = -1;
    // Bytes of a code unit that straddles two words
    private int carry;
    private int carried;

    private boolean viable = true;
    private boolean bom;
    private long units;
    private long plausible;

    // 0: recording disabled, the first miss eliminates this probe
    // n: record miss offsets, the n-th miss eliminates this probe
    private final int missLimit;
    private List<Long> misses;

    public Utf32Probe(boolean bigEndian) {
        this(bigEndian, 0);
    }

    public Utf32Probe(boolean bigEndian, int missLimit) {
        if (missLimit < 0)
            throw new IllegalArgumentException("missLimit: " + missLimit);
        this.bigEndian = bigEndian;
        this.missLimit = missLimit;
    }

    @Override
    public boolean feed(long word, int length, long offset, long totalSize) {
        if (offset < 0 || totalSize < 0) {
            throw new IllegalArgumentException("offset: " + offset + ", totalSize: " + totalSize);
        }
        if (!viable) return false;

        // Continuity is checked only when both offsets are known
        if (lastOffset >= 0 && offset != lastOffset + 8) {
            carry = 0;
            carried = 0;
        }
        lastOffset = offset;

        if (offset == 0 && length >= 4 && order((int) word) == 0xFEFF) {
            bom = true;
        }

        // At the start of a new run, skip to the next 4-byte boundary of the file
        int skip = carried == 0 ? (int) (-offset & 3) : 0;

        if (skip == 0 && carried == 0 && length == 8) {
            // Fast path: the word holds exactly two code units
            if (!(accept((int) word, offset)
                && accept((int) (word >>> 32), offset + 4))) {
                return false;
            }
        } else {
            // Slow path: assemble code units byte by byte
            for (int i = skip; i < length; i++) {
                carry |= ((int) (word >>> (8 * i)) & 0xFF) << (8 * carried);
                if (++carried == 4) {
                    int unit = carry;
                    carry = 0;
                    carried = 0;
                    // The unit may have started in the previous word
                    if (!accept(unit, offset + i - 3)) return false;
                }
            }
        }

        if (offset + 8 >= totalSize && carried > 0) {
            // Incomplete code unit at the end of the stream
            long start = offset + length - carried;
            carry = 0;
            carried = 0;
            return miss(start);
        }
        return true;
    }

    /// Accepts one code unit as read in little-endian order.
    /// @param offset byte offset of the code unit
    private boolean accept(int raw, long offset) {
        if (!viable) return false;
        int cp = order(raw);
        // Reject values above U+10FFFF and surrogate code points
        if (Integer.compareUnsigned(cp, 0x10FFFF) > 0 || (cp & 0xFFFFF800) == 0xD800) {
            return miss(offset);
        }
        units++;
        if (isPlausible(cp)) plausible++;
        return true;
    }

    @Override
    public double confidence() {
        if (!viable || units == 0) return 0.0;
        int missCount = misses == null ? 0 : misses.size();
        if (bom && missCount == 0) return 1.0;
        // Tolerated misses count as implausible units
        double ratio = (double) plausible / (units + missCount);
        // Discount results that are based on very few code units
        double evidence = units / (units + 4.0);
        return ratio * ratio * evidence;
    }

    @Override
    public List<Long> missOffsets() {
        return misses == null ? List.of() : List.copyOf(misses);
    }

    @Override
    public Charset charset() {
        return bigEndian ? StandardCharsets.UTF_32BE : StandardCharsets.UTF_32LE;
    }

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }

    private int order(int raw) {
        return bigEndian ? Integer.reverseBytes(raw) : raw;
    }

    private static boolean isPlausible(int cp) {
        if (cp >= 0x20 && cp < 0x7F) return true;
        if (cp == '\n' || cp == '\r' || cp == '\t') return true;
        return switch (Character.getType(cp)) {
            case Character.CONTROL, Character.PRIVATE_USE, Character.UNASSIGNED -> false;
            default -> true;
        };
    }
}
