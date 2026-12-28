package com.mammb.code.piecetree.core;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Locale;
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

    // -- scan ----------------------------------------------------------------

    public static Scan nextLfClose(MemorySegment seg, Charset cs) {
        final int unit = unit(cs);
        final var scan = nextLf(seg, cs);
        return (from, to) -> {
            long offset = scan.apply(from, to);
            return (offset >= 0) ? offset + unit : offset;
        };
    }

    public static Scan nextLf(MemorySegment seg, Charset cs) {
        if (cs == null) return (from, to) -> nextLfByte(seg, from, to);
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE"         -> (from, to) -> nextLfUtf16BE(seg, from, to);
            case "UTF-16LE", "X-UTF-16LE-BOM" -> (from, to) -> nextLfUtf16LE(seg, from, to);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM" -> (from, to) -> nextLfUtf32BE(seg, from, to);
            case "UTF-32LE", "X-UTF-32LE-BOM" -> (from, to) -> nextLfUtf32LE(seg, from, to);
            default -> (from, to) -> nextLfByte(seg, from, to);
        };
    }

    public static Scan countLines(MemorySegment seg, Charset cs) {
        final int unit = unit(cs);
        final var scan = countLf(seg, cs);
        return (from, to) -> {
            long n = scan.apply(from, to);
            long d = to - from;
            return (d % unit == 0 && scan.apply(to - unit, to) > 0) ? n : n + 1;
        };
    }

    public static Scan countLf(MemorySegment seg, Charset cs) {
        if (cs == null) return (from, to) -> countLfByte(seg, from, to);
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE"         -> (from, to) -> countLfUtf16BE(seg, from, to);
            case "UTF-16LE", "X-UTF-16LE-BOM" -> (from, to) -> countLfUtf16LE(seg, from, to);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM" -> (from, to) -> countLfUtf32BE(seg, from, to);
            case "UTF-32LE", "X-UTF-32LE-BOM" -> (from, to) -> countLfUtf32LE(seg, from, to);
            default -> (from, to) -> countLfByte(seg, from, to);
        };
    }

    public static Scan nextLfUntil(MemorySegment seg, Charset cs, int n) {
        if (cs == null) return (from, to) -> MemorySegments.nextLfUntilByte(seg, from, to, n);
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE"         -> (from, to) -> MemorySegments.nextLfUntilUtf16BE(seg, from, to, n);
            case "UTF-16LE", "X-UTF-16LE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf16LE(seg, from, to, n);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf32BE(seg, from, to, n);
            case "UTF-32LE", "X-UTF-32LE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf32LE(seg, from, to, n);
            default -> (from, to) -> MemorySegments.nextLfUntilByte(seg, from, to, n);
        };
    }

    public static Scan nextLfUntil(MemorySegment seg, Charset cs, int n, Feeder feeder) {
        if (cs == null) return (from, to) -> MemorySegments.nextLfUntilByte(seg, from, to, n, feeder);
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE"         -> (from, to) -> MemorySegments.nextLfUntilUtf16BE(seg, from, to, n, feeder);
            case "UTF-16LE", "X-UTF-16LE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf16LE(seg, from, to, n, feeder);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf32BE(seg, from, to, n, feeder);
            case "UTF-32LE", "X-UTF-32LE-BOM" -> (from, to) -> MemorySegments.nextLfUntilUtf32LE(seg, from, to, n, feeder);
            default -> (from, to) -> MemorySegments.nextLfUntilByte(seg, from, to, n, feeder);
        };
    }

    public static Scan nextLfUntilClose(MemorySegment seg, Charset cs, int n) {
        final int unit = unit(cs);
        final var scan = nextLfUntil(seg, cs, n);
        return (from, to) -> {
            long offset = scan.apply(from, to);
            return (offset < 0) ? to : offset + unit;
        };
    }

    public static Scan nextLfUntilClose(MemorySegment seg, Charset cs, int n, Feeder feeder) {
        final int unit = unit(cs);
        final var scan = nextLfUntil(seg, cs, n, feeder);
        return (from, to) -> {
            long offset = scan.apply(from, to);
            return (offset < 0) ? to : offset + unit;
        };
    }

    // -- next ----------------------------------------------------------------

    public static long nextLfByte(MemorySegment seg, long from, long to) {
        return find(seg, from, to, 1, LF_BYTE, LOW_8, 1, null);
    }
    public static long nextLfUtf16LE(MemorySegment seg, long from, long to) {
        return find(seg, from, to, 1, LF_UTF16_LE, LOW_16, 2, null);
    }
    public static long nextLfUtf16BE(MemorySegment seg, long from, long to) {
        return find(seg, from, to, 1, LF_UTF16_BE, LOW_16, 2, null);
    }
    public static long nextLfUtf32LE(MemorySegment seg, long from, long to) {
        return find(seg, from, to, 1, LF_UTF32_LE, LOW_32, 4, null);
    }
    public static long nextLfUtf32BE(MemorySegment seg, long from, long to) {
        return find(seg, from, to, 1, LF_UTF32_BE, LOW_32, 4, null);
    }

    // -- next until ----------------------------------------------------------

    public static long nextLfUntilByte(MemorySegment seg, long from, long to, long n) {
        return find(seg, from, to, n, LF_BYTE, LOW_8, 1, null);
    }
    public static long nextLfUntilUtf16LE(MemorySegment seg, long from, long to, long n) {
        return find(seg, from, to, n, LF_UTF16_LE, LOW_16, 2, null);
    }
    public static long nextLfUntilUtf16BE(MemorySegment seg, long from, long to, long n) {
        return find(seg, from, to, n, LF_UTF16_BE, LOW_16, 2, null);
    }
    public static long nextLfUntilUtf32LE(MemorySegment seg, long from, long to, long n) {
        return find(seg, from, to, n, LF_UTF32_LE, LOW_32, 4, null);
    }
    public static long nextLfUntilUtf32BE(MemorySegment seg, long from, long to, long n) {
        return find(seg, from, to, n, LF_UTF32_BE, LOW_32, 4, null);
    }

    public static long nextLfUntilByte(MemorySegment seg, long from, long to, long n, Feeder feeder) {
        return find(seg, from, to, n, LF_BYTE, LOW_8, 1, feeder);
    }
    public static long nextLfUntilUtf16LE(MemorySegment seg, long from, long to, long n, Feeder feeder) {
        return find(seg, from, to, n, LF_UTF16_LE, LOW_16, 2, feeder);
    }
    public static long nextLfUntilUtf16BE(MemorySegment seg, long from, long to, long n, Feeder feeder) {
        return find(seg, from, to, n, LF_UTF16_BE, LOW_16, 2, feeder);
    }
    public static long nextLfUntilUtf32LE(MemorySegment seg, long from, long to, long n, Feeder feeder) {
        return find(seg, from, to, n, LF_UTF32_LE, LOW_32, 4, feeder);
    }
    public static long nextLfUntilUtf32BE(MemorySegment seg, long from, long to, long n, Feeder feeder) {
        return find(seg, from, to, n, LF_UTF32_BE, LOW_32, 4, feeder);
    }

    // -- count ---------------------------------------------------------------

    public static long countLfByte(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_BYTE, LOW_8, null);
    }
    public static long countLfUtf16LE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_LE, LOW_16, null);
    }
    public static long countLfUtf16BE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF16_BE, LOW_16, null);
    }
    public static long countLfUtf32LE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_LE, LOW_32, null);
    }
    public static long countLfUtf32BE(MemorySegment seg, long from, long to) {
        return count(seg, from, to, LF_UTF32_BE, LOW_32, null);
    }

    // -- private -------------------------------------------------------------

    private static long find(MemorySegment seg, long from, long to, long n,
            long nl, long low, int unit, Feeder feeder) {
        Objects.checkFromToIndex(from, to, seg.byteSize());
        if (n < 1) {
            throw new IllegalArgumentException("n must be positive: " + n);
        }
        for (long i = from; i < to; i += 8) {
            long word = word(seg, i);
            long t = lfBits(word, i, to, nl, low);
            if (t == 0) {
                if (feeder != null) feeder.feed(word, i, seg.byteSize());
                continue; // Most words have no LF, so skip the bit counting.
            }
            int found = Long.bitCount(t);
            if (found >= n) {
                // Clear the lowest set bit until the n-th match becomes the lowest one.
                for (; n > 1; n--) {
                    t &= t - 1;
                }
                // Byte index of that bit, rounded down to the lane start.
                long ret = i + ((Long.numberOfTrailingZeros(t) >>> 3) & -unit);
                if (feeder != null) feeder.feed(word, i, ret + unit);
                return ret;
            } else {
                if (feeder != null) feeder.feed(word, i, seg.byteSize());
            }
            n -= found;
        }
        return -1;
    }

    private static long count(MemorySegment seg, long from, long to, long nl, long low, Feeder feeder) {
        Objects.checkFromToIndex(from, to, seg.byteSize());
        long count = 0;
        for (long i = from; i < to; i += 8) {
            long word = word(seg, i);
            if (feeder != null) feeder.feed(word, i, seg.byteSize());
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

    private static int unit(Charset cs) {
        if (cs == null) return 1;
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE", "UTF-16LE", "X-UTF-16LE-BOM" -> 2;
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM", "UTF-32LE", "X-UTF-32LE-BOM" -> 4;
            default -> 1;
        };
    }

}
