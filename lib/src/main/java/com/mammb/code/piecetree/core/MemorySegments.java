package com.mammb.code.piecetree.core;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;

public abstract class MemorySegments {

    private static final ValueLayout.OfLong LE_LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    // LF repeated in every lane, as seen by a little-endian load.
    private static final long LF_BYTE     = 0x0A0A0A0A0A0A0A0AL;
    private static final long LF_UTF16_LE = 0x000A000A000A000AL;
    private static final long LF_UTF16_BE = 0x0A000A000A000A00L;
    private static final long LF_UTF32_LE = 0x0000000A0000000AL;
    private static final long LF_UTF32_BE = 0x0A0000000A000000L;

    // All bits of each lane except its high bit.
    private static final long LOW_8  = 0x7F7F7F7F7F7F7F7FL;
    private static final long LOW_16 = 0x7FFF7FFF7FFF7FFFL;
    private static final long LOW_32 = 0x7FFFFFFF7FFFFFFFL;

    private MemorySegments() { }

    public static long word(MemorySegment seg, long offset) {
        long size = seg.byteSize();
        if (offset + 8 <= size) {
            return seg.get(LE_LONG, offset);
        }
        // Tail: assemble the remaining bytes, leaving the upper bytes zero.
        Objects.checkIndex(offset, size);
        long word = 0;
        for (int i = 0; offset + i < size; i++) {
            word |= (seg.get(ValueLayout.JAVA_BYTE, offset + i) & 0xFFL) << (i << 3);
        }
        return word;
    }

    // -- next ----------------------------------------------------------------

    public static long nextLfByte(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, 1, LF_BYTE, LOW_8, 1, null);
    }
    public static long nextLfUtf16Le(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, 1, LF_UTF16_LE, LOW_16, 2, null);
    }
    public static long nextLfUtf16Be(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, 1, LF_UTF16_BE, LOW_16, 2, null);
    }
    public static long nextLfUtf32Le(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, 1, LF_UTF32_LE, LOW_32, 4, null);
    }
    public static long nextLfUtf32Be(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, 1, LF_UTF32_BE, LOW_32, 4, null);
    }

    // -- next until ----------------------------------------------------------

    public static long nextLfUntilByte(MemorySegment seg, long from, long to, long n) {
        return scan(seg, from, to, n, LF_BYTE, LOW_8, 1, null);
    }
    public static long nextLfUntilUtf16Le(MemorySegment seg, long from, long to, long n) {
        return scan(seg, from, to, n, LF_UTF16_LE, LOW_16, 2, null);
    }
    public static long nextLfUntilUtf16Be(MemorySegment seg, long from, long to, long n) {
        return scan(seg, from, to, n, LF_UTF16_BE, LOW_16, 2, null);
    }
    public static long nextLfUntilUtf32Le(MemorySegment seg, long from, long to, long n) {
        return scan(seg, from, to, n, LF_UTF32_LE, LOW_32, 4, null);
    }
    public static long nextLfUntilUtf32Be(MemorySegment seg, long from, long to, long n) {
        return scan(seg, from, to, n, LF_UTF32_BE, LOW_32, 4, null);
    }

    // -- count ---------------------------------------------------------------

    public static long countLfByte(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_BYTE, LOW_8);
    }
    public static long countLfUtf16LE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_LE, LOW_16);
    }
    public static long countLfUtf16BE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_BE, LOW_16);
    }
    public static long countLfUtf32LE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_LE, LOW_32);
    }
    public static long countLfUtf32BE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_BE, LOW_32);
    }

    // -- private -------------------------------------------------------------

    private static long scan(MemorySegment seg, long from, long to, long n,
            long nl, long low, int unit, Feeder feeder) {
        Objects.checkFromToIndex(from, to, seg.byteSize());
        if (n < 1) {
            throw new IllegalArgumentException("n must be positive: " + n);
        }
        for (long i = from; i < to; i += 8) {
            long word = word(seg, i);
            if (feeder != null) feeder.feed(word, i, seg.byteSize());
            long t = lfBits(word, i, to, nl, low);
            if (t == 0) {
                continue; // Most words have no LF, so skip the bit counting.
            }
            int found = Long.bitCount(t);
            if (found >= n) {
                // Clear the lowest set bit until the n-th match becomes the lowest one.
                for (; n > 1; n--) {
                    t &= t - 1;
                }
                // Byte index of that bit, rounded down to the lane start.
                return i + ((Long.numberOfTrailingZeros(t) >>> 3) & -unit);
            }
            n -= found;
        }
        return -1;
    }

    private static long count(MemorySegment seg, long from, long to, long nl, long low) {
        Objects.checkFromToIndex(from, to, seg.byteSize());
        long count = 0;
        for (long i = from; i < to; i += 8) {
            long word = word(seg, i);
            count += Long.bitCount(lfBits(word, i, to, nl, low));
        }
        return count;
    }

    // Reads the word at 'offset' and sets only the high bit of each LF lane that lies before 'to'.
    private static long lfBits(long word, long offset, long to, long nl, long low) {
        long x = word ^ nl; // LF lanes become zero
        long t = ~(((x & low) + low) | x | low);
        long rest = to - offset;
        return (rest >= 8) ? t : t & ((1L << (rest << 3)) - 1);
    }

}
