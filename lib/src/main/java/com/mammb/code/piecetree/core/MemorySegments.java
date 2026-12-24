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

    public static long nextLfByte(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, LF_BYTE, LOW_8, 1);
    }
    public static long nextLfUtf16Le(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, LF_UTF16_LE, LOW_16, 2);
    }
    public static long nextLfUtf16Be(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, LF_UTF16_BE, LOW_16, 2);
    }
    public static long nextLfUtf32Le(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, LF_UTF32_LE, LOW_32, 4);
    }
    public static long nextLfUtf32Be(MemorySegment seg, long from, long to) {
        return scan(seg, from, to, LF_UTF32_BE, LOW_32, 4);
    }

    public static long countLfByte(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_BYTE, LOW_8);
    }
    public static long countLfUtf16Le(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_LE, LOW_16);
    }
    public static long countLfUtf16Be(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_BE, LOW_16);
    }
    public static long countLfUtf32Le(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_LE, LOW_32);
    }
    public static long countLfUtf32Be(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_BE, LOW_32);
    }

    private static long scan(MemorySegment seg, long from, long to, long nl, long low, int unit) {
        for (long i = from; i < to; i += 8) {
            long t = matches(word(seg, i), nl, low);
            if (t != 0) {
                // Byte index of the matched bit, rounded down to the lane start.
                long pos = i + ((Long.numberOfTrailingZeros(t) >>> 3) & -unit);
                // The first match is out of range, so there is no match at all.
                return (pos + unit <= to) ? pos : -1;
            }
        }
        return -1;
    }

    private static long count(MemorySegment seg, long from, long to, long nl, long low) {
        Objects.checkFromToIndex(from, to, seg.byteSize());
        long count = 0;
        long i = from;
        for (; to - i >= 8; i += 8) {
            count += Long.bitCount(matches(seg.get(LE_LONG, i), nl, low));
        }
        if (i < to) {
            // Tail of 1 to 7 bytes: drop the lanes at or beyond 'to'.
            long inRange = (1L << ((to - i) << 3)) - 1;
            count += Long.bitCount(matches(word(seg, i), nl, low) & inRange);
        }
        return count;
    }

    // Sets only the high bit of each lane equal to LF, so bitCount() is the number of matches.
    private static long matches(long word, long nl, long low) {
        long x = word ^ nl; // LF lanes become zero
        return ~(((x & low) + low) | x | low);
    }
}
