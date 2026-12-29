package com.mammb.code.piecetree.core;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.Objects;

public interface SegmentScan {

    long nextEol(long from, long to, int n, Feeder feeder);

    default long nextEol(long from, long to) {
        return nextEol(from, to, 1, null);
    }

    default long nextEol(long from) {
        return nextEol(from, segmentSize(), 1, null);
    }

    default boolean hasTrailingEmpty() {
        return segmentSize() == 0 || segmentSize() % unit() == 0 && nextEol(segmentSize() - unit()) >= 0;
    }

    long countLines(long from, long to);

    long segmentSize();

    long unit();

    static SegmentScan of(MemorySegment seg, Charset cs) {
        String name = (cs == null) ? "" : cs.name().toUpperCase(Locale.ROOT);
        return switch (name) {
            case "UTF-16", "UTF-16BE"
                -> new SegmentScanImpl(seg, 2, 0x0A000A000A000A00L, 0x7FFF7FFF7FFF7FFFL);
            case "UTF-16LE", "X-UTF-16LE-BOM"
                -> new SegmentScanImpl(seg, 2, 0x000A000A000A000AL, 0x7FFF7FFF7FFF7FFFL);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM"
                -> new SegmentScanImpl(seg, 4, 0x0A0000000A000000L, 0x7FFFFFFF7FFFFFFFL);
            case "UTF-32LE", "X-UTF-32LE-BOM"
                -> new SegmentScanImpl(seg, 4, 0x0000000A0000000AL, 0x7FFFFFFF7FFFFFFFL);
            default
                -> new SegmentScanImpl(seg, 1, 0x0A0A0A0A0A0A0A0AL, 0x7F7F7F7F7F7F7F7FL);
        };
    }

    class SegmentScanImpl implements SegmentScan {

        private static final ValueLayout.OfLong LE_LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

        private final MemorySegment seg;
        private final int unit;
        private final long nl;
        private final long low;

        SegmentScanImpl(MemorySegment segment, int unit, long nl, long low) {
            this.seg = segment;
            this.unit = unit;
            this.nl = nl;
            this.low = low;
        }

        @Override
        public long nextEol(long from, long to, int n, Feeder feeder) {
            long offset = find(from, to, n, feeder);
            return (offset >= 0) ? offset + unit : offset;
        }

        @Override
        public long countLines(long from, long to) {
            if (from >= to) return 0;
            long n = count(from, to);
            long d = to - from;
            return (d % unit == 0 && count(to - unit, to) > 0) ? n : n + 1;
        }

        @Override
        public long segmentSize() {
            return seg.byteSize();
        }

        @Override
        public long unit() {
            return unit;
        }

        private long word(long offset) {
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

        private long find(long from, long to, long n, Feeder feeder) {
            if (n < 1) {
                throw new IllegalArgumentException("n must be positive: " + n);
            }
            for (long i = from; i < to; i += 8) {
                long word = word(i);
                long t = lfBits(word, i, to);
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
                    if (feeder != null) feeder.feed(word, Math.clamp(ret + unit - i, 0, 8), i, seg.byteSize());
                    return ret;
                } else {
                    if (feeder != null) feeder.feed(word, i, seg.byteSize());
                }
                n -= found;
            }
            return -1;
        }

        private long count(long from, long to) {
            Objects.checkFromToIndex(from, to, seg.byteSize());
            long count = 0;
            for (long i = from; i < to; i += 8) {
                long word = word(i);
                count += Long.bitCount(lfBits(word, i, to));
            }
            return count;
        }

        // Reads the word at 'offset' and sets only the high bit of each LF lane that lies before 'to'.
        private long lfBits(long word, long offset, long to) {
            long x = word ^ nl; // LF lanes become zero
            long t = ~(((x & low) + low) | x | low);
            long rest = to - offset;
            return (rest >= 8) ? t : t & ((1L << (rest << 3)) - 1);
        }

    }

}
