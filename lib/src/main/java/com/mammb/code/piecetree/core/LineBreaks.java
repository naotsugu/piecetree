package com.mammb.code.piecetree.core;

import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Locale;

import static java.lang.foreign.ValueLayout.*;

public sealed interface LineBreaks {

    /// Offset of the first LF code unit in [from, to), or -1. {@code from} must be unit-aligned.
    /// Requires 'from' to be on a unit boundary. Truncates any trailing partial unit if the range is not a unit-aligned.
    long next(MemorySegment s, long from, long to);

    /// Bytes per ASCII code unit.
    int unit();

    /// Creates a LineBreaks for the given charset; null means a single-byte LF.
    /// Note: "UTF-16" and "UTF-32" are treated as big-endian, so callers must pass an
    /// explicit LE charset when a little-endian BOM has been detected.
    static LineBreaks of(Charset cs) {
        if (cs == null) return new Uni();
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE"         -> new Utf16(true);
            case "UTF-16LE", "X-UTF-16LE-BOM" -> new Utf16(false);
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM" -> new Utf32(true);
            case "UTF-32LE", "X-UTF-32LE-BOM" -> new Utf32(false);
            default -> new Uni();
        };
    }

    /// One LF = one 0x0A byte. SWAR: 8 bytes (8 units) per iteration.
    record Uni() implements LineBreaks {
        private static final long NL   = 0x0A0A0A0A0A0A0A0AL;
        private static final long LOW7 = 0x7F7F7F7F7F7F7F7FL;
        private static final OfLong LE_LONG = JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

        @Override
        public long next(MemorySegment seg, long from, long to) {
            long i = from;
            for (; i + 8 <= to; i += 8) {
                long x = seg.get(LE_LONG, i) ^ NL;            // LF bytes become 0x00
                long t = ~(((x & LOW7) + LOW7) | x | LOW7); // 0x80 exactly at zero bytes
                if (t != 0) {
                    return i + (Long.numberOfTrailingZeros(t) >>> 3);
                }
            }
            for (; i < to; i++) {
                if (seg.get(JAVA_BYTE, i) == '\n') {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int unit() {
            return 1;
        }
    }

    /// One LF = one 16-bit code unit 0x000A. SWAR: 8 bytes (4 units) per iteration.
    record Utf16(boolean bigEndian) implements LineBreaks {
        private static final long LOW15 = 0x7FFF7FFF7FFF7FFFL;
        private static final OfShort LE_SHORT = JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        private static final OfShort BE_SHORT = JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        private static final OfLong  LE_LONG  = JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

        @Override
        public long next(MemorySegment seg, long from, long to) {
            // By reading it in little-endian, the least significant bits always reside at the lowest memory address.
            long nl = bigEndian ? 0x0A000A000A000A00L : 0x000A000A000A000AL;
            long i = from;
            for (; i + 8 <= to; i += 8) {
                long x = seg.get(LE_LONG, i) ^ nl;
                long t = ~(((x & LOW15) + LOW15) | x | LOW15);
                if (t != 0) {
                    int unitIndex = Long.numberOfTrailingZeros(t) >>> 4;
                    return i + ((long) unitIndex << 1);
                }
            }
            var shortLayout = bigEndian ? BE_SHORT : LE_SHORT;
            for (; i + 2 <= to; i += 2) {
                if (seg.get(shortLayout, i) == 0x000A) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int unit() {
            return 2;
        }
    }

    /// One LF = one 32-bit code unit 0x0000000A. SWAR: 8 bytes (2 units) per iteration.
    record Utf32(boolean bigEndian) implements LineBreaks {
        private static final long LOW31 = 0x7FFFFFFF7FFFFFFFL;
        private static final OfInt  LE_INT  = JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        private static final OfInt  BE_INT  = JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        private static final OfLong LE_LONG = JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

        @Override
        public long next(MemorySegment seg, long from, long to) {
            // By reading it in little-endian, the least significant bits always reside at the lowest memory address.
            long nl = bigEndian ? 0x0A0000000A000000L : 0x0000000A0000000AL;
            long i = from;
            for (; i + 8 <= to; i += 8) {
                long x = seg.get(LE_LONG, i) ^ nl;
                long t = ~(((x & LOW31) + LOW31) | x | LOW31);
                if (t != 0) {
                    int unitIndex = Long.numberOfTrailingZeros(t) >>> 5;
                    return i + ((long) unitIndex << 2);
                }
            }
            var intLayout = bigEndian ? BE_INT : LE_INT;
            for (; i + 4 <= to; i += 4) {
                if (seg.get(intLayout, i) == 0x0000000A) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int unit() {
            return 4;
        }
    }

}
