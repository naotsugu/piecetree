package com.mammb.code.piecetree.cs;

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
    public boolean feed(long word, long offset, long totalSize) {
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
        int length = Math.clamp(totalSize - offset, 0, 8);

        if (offset == 0 && length >= 4 && order((int) (word >>> 32)) == 0xFEFF) {
            bom = true;
        }

        // At the start of a new run, skip to the next 4-byte boundary of the file
        int skip = (carried == 0) ? (int) (-offset & 3) : 0;

        if (skip == 0 && carried == 0 && length == 8) {
            // Fast path: the word holds exactly two code units
            if (!(accept((int) (word >>> 32), offset)
                && accept((int) word, offset + 4))) {
                return false;
            }
        } else {
            // Slow path: assemble code units byte by byte
            for (int i = skip; i < length; i++) {
                carry = (carry << 8) | ((int) (word >>> (56 - 8 * i)) & 0xFF);
                if (++carried == 4) {
                    carried = 0;
                    // The unit may have started in the previous word
                    if (!accept(carry, offset + i - 3)) return false;
                }
            }
        }

        if (offset + 8 >= totalSize && carried > 0) {
            // Incomplete code unit at the end of the stream
            long start = offset + length - carried;
            carried = 0;
            return miss(start);
        }
        return true;
    }

    /// Accepts one code unit as read in big-endian order.
    /// @param offset byte offset of the code unit, or -1 if unknown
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

    /// Returns 1.0 for a BOM without misses. Otherwise, the score is the squared share of
    /// plausible code points (not control, private use or unassigned), scaled by the amount
    /// of evidence ({@code n / (n + 4)}). Recorded misses count as implausible units.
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

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }

    private int order(int raw) {
        return bigEndian ? raw : Integer.reverseBytes(raw);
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
