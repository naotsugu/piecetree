package com.mammb.code.piecetree.core;

import org.junit.jupiter.api.Test;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class LineBreaksTest {

    /// Reference implementation: unit-by-unit scan.
    private static long naive(MemorySegment s, long from, long to, int unit, boolean be) {
        for (long i = from; i + unit <= to; i += unit) {
            long v = 0;
            for (int k = 0; k < unit; k++) {
                int b = s.get(ValueLayout.JAVA_BYTE, i + (be ? k : unit - 1 - k)) & 0xFF;
                v = (v << 8) | b;
            }
            if (v == 0x0A) return i;
        }
        return -1;
    }

    @Test
    void matchesNaiveOnRandomData() {
        var rnd = new Random(42);
        record Case(LineBreaks lb, boolean be) { }
        var cases = List.of(
            new Case(new LineBreaks.Uni(), false),
            new Case(new LineBreaks.Utf16(false), false), new Case(new LineBreaks.Utf16(true), true),
            new Case(new LineBreaks.Utf32(false), false), new Case(new LineBreaks.Utf32(true), true));

        try (Arena arena = Arena.ofConfined()) {
            for (Case c : cases) {
                int unit = c.lb().unit();
                for (int iter = 0; iter < 20_000; iter++) {
                    int units = 1 + rnd.nextInt(64);
                    MemorySegment s = arena.allocate((long) units * unit + rnd.nextInt(unit)); // may leave a tail
                    for (long i = 0; i < s.byteSize(); i++) {
                        // Mix LF, NUL, 0x0A in the "wrong" byte lane, and arbitrary bytes.
                        int r = rnd.nextInt(8);
                        s.set(ValueLayout.JAVA_BYTE, i, (byte) (r == 0 ? 0x0A : r == 1 ? 0 : rnd.nextInt(256)));
                    }
                    long from = (long) rnd.nextInt(units) * unit;
                    long to = from + rnd.nextInt((int) (s.byteSize() - from) + 1);
                    assertEquals(naive(s, from, to, unit, c.be()), c.lb().next(s, from, to),
                        () -> c + " from=" + from + " to=" + to);
                }
            }
        }
    }

    @Test
    void doesNotMatchHalfOfAnotherCharacter() {
        try (Arena arena = Arena.ofConfined()) {
            // U+0A41 in UTF-16LE is 41 0A: the 0x0A byte must not be reported as LF.
            MemorySegment s = arena.allocate(8);
            s.set(ValueLayout.JAVA_BYTE, 0, (byte) 0x41);
            s.set(ValueLayout.JAVA_BYTE, 1, (byte) 0x0A);
            assertEquals(-1, new LineBreaks.Utf16(false).next(s, 0, 8));
        }
    }

}
