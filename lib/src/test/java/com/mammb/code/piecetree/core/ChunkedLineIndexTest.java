package com.mammb.code.piecetree.core;

import org.junit.jupiter.api.Test;
import com.mammb.code.piecetree.core.ChunkedLineIndex.ChunkIndex;
import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ChunkedLineIndexTest {

    private record Enc(String name, LineBreaks lb, Charset cs, boolean be) {
    }

    private static final List<Enc> ENCODINGS = List.of(
        new Enc("UTF-8", new LineBreaks.Uni(), StandardCharsets.UTF_8, false),
        new Enc("UTF-16LE", new LineBreaks.Utf16(false), StandardCharsets.UTF_16LE, false),
        new Enc("UTF-16BE", new LineBreaks.Utf16(true), StandardCharsets.UTF_16BE, true),
        new Enc("UTF-32LE", new LineBreaks.Utf32(false), Charset.forName("UTF-32LE"), false),
        new Enc("UTF-32BE", new LineBreaks.Utf32(true), Charset.forName("UTF-32BE"), true));

    /// All multiples of 4 so that every chunk offset is unit-aligned for every encoding.
    private static final long[] CHUNK_SIZES = {4, 8, 12, 28, 64, 1000, 4096, 1 << 20};

    private static List<String> texts() {
        return List.of(
            "",
            "\n",
            "\n\n\n",
            "abc",
            "abc\n",
            "a\nb\nc",
            "\r\n",
            "あ\nい\r\nう\n",
            "《》\n《\n",                       // U+300A contains a 0x0A byte in one of the lanes
            manyLines(1000),                    // more lines than STRIDE per chunk for big chunks
            manyLines(1000) + "tail",           // unterminated last line
            "x".repeat(5000),                   // one huge line spanning many chunks
            "x".repeat(5000) + "\ny");
    }

    private static String manyLines(int n) {
        var sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append("x".repeat(i % 7));       // includes empty lines
            if (i % 11 == 0) sb.append('《');
            sb.append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ reference implementation

    private static boolean isLf(byte[] b, int i, int u, boolean be) {
        for (int k = 0; k < u; k++) {
            int v = b[i + k] & 0xFF;
            boolean lowByte = be ? (k == u - 1) : (k == 0);
            if (v != (lowByte ? 0x0A : 0)) return false;
        }
        return true;
    }

    /// Line start offsets: 0 and the offset after every LF unit (a trailing empty line starts at size).
    private static long[] expectedStarts(byte[] b, int u, boolean be) {
        var list = new ArrayList<Long>();
        list.add(0L);
        for (int i = 0; i + u <= b.length; i += u) {
            if (isLf(b, i, u, be)) list.add((long) (i + u));
        }
        return list.stream().mapToLong(Long::longValue).toArray();
    }

    /// Index of the largest start that is <= off.
    private static int lineOf(long[] starts, long off) {
        int p = Arrays.binarySearch(starts, off);
        return p >= 0 ? p : -p - 2;
    }

    private static ChunkIndex[] chunksOf(MemorySegment seg, LineBreaks lb, long chunk) {
        long size = seg.byteSize();
        int n = (int) Math.max(1, (size + chunk - 1) / chunk);
        var r = new ChunkIndex[n];
        for (int i = 0; i < n; i++) {
            long s = DocumentReader.boundary(seg, lb, i * chunk);
            long e = DocumentReader.boundary(seg, lb, (i + 1) * chunk);
            r[i] = DocumentReader.indexChunk(seg, lb, s, e);
        }
        return r;
    }

    /// Allocation-free on success; the message is built only when the values differ.
    private static void check(long expected, long actual, String ctx, String what, long arg) {
        if (expected != actual) {
            fail(ctx + " " + what + "=" + arg + " expected=" + expected + " actual=" + actual);
        }
    }

    /// A handful of prefix lengths in [1, n - 1]: the extremes and a few in between.
    private static int[] sampleCounts(int n) {
        return IntStream.of(1, 2, n / 3, n / 2, n - 2, n - 1)
            .filter(k -> k >= 1 && k < n)
            .distinct()
            .toArray();
    }

    // ------------------------------------------------------------ tests

    @Test
    void completeIndexMatchesReference() {
        forEachCase((ctx, seg, enc, starts, chunk) -> {
            var idx = new ChunkedLineIndex(seg, enc.lb(), chunksOf(seg, enc.lb(), chunk), true);
            long size = seg.byteSize();

            assertEquals(starts.length, idx.lineCount(), ctx);
            for (int j = 0; j < starts.length; j++) {
                check(starts[j], idx.lineToOffset(j), ctx, "line", j);
            }
            assertEquals(-1, idx.lineToOffset(starts.length), ctx);
            assertEquals(-1, idx.lineToOffset(-1), ctx);

            for (long off = 0; off <= size; off++) {
                check(lineOf(starts, off), idx.offsetToLine(off), ctx, "off", off);
            }
            assertEquals(starts.length - 1, idx.offsetToLine(size + 5), ctx);
            assertEquals(-1, idx.offsetToLine(-1), ctx);
        });
    }

    @Test
    void partialIndexCoversOnlyThePrefix() {
        forEachCase((ctx, seg, enc, starts, chunk) -> {
            ChunkIndex[] all = chunksOf(seg, enc.lb(), chunk);
            long size = seg.byteSize();
            for (int k : sampleCounts(all.length)) {
                var idx = new ChunkedLineIndex(seg, enc.lb(), Arrays.copyOf(all, k), false);
                long covered = all[k - 1].end();
                String c = ctx + " k=" + k;

                int known = 0;
                while (known < starts.length && starts[known] < covered) known++;

                assertEquals(known, idx.lineCount(), c);
                for (int j = 0; j < known; j++) {
                    check(starts[j], idx.lineToOffset(j), c, "line", j);
                }
                for (int j = known; j < known + 3; j++) {
                    check(-1, idx.lineToOffset(j), c, "line", j);
                }

                // Sampled offsets inside the covered range, plus every offset just before its end.
                long step = Math.max(1, covered / 2000);
                for (long off = 0; off < covered; off += step) {
                    check(lineOf(starts, off), idx.offsetToLine(off), c, "off", off);
                }
                for (long off = Math.max(0, covered - 16); off < covered; off++) {
                    check(lineOf(starts, off), idx.offsetToLine(off), c, "off", off);
                }

                for (long off = covered; off <= Math.min(size, covered + 3); off++) {
                    check(-1, idx.offsetToLine(off), c, "off", off);
                }
            }
        });
    }

    @Test
    void boundaryIsTheFirstLineStartAtOrAfterOffset() {
        forEachCase((ctx, seg, enc, starts, chunk) -> {
            long size = seg.byteSize();
            int u = enc.lb().unit();
            for (long off = 0; off <= size + 8; off += u) {
                int p = Arrays.binarySearch(starts, off);
                int i = p >= 0 ? p : -p - 1;
                long expected = (i < starts.length) ? starts[i] : size;
                check(expected, DocumentReader.boundary(seg, enc.lb(), off), ctx, "off", off);
            }
        });
    }

    @Test
    void emptyChunkHasNoCheckpoints() {
        var seg = MemorySegment.ofArray(new byte[0]);
        ChunkIndex ci = DocumentReader.indexChunk(seg, new LineBreaks.Uni(), 0, 0);
        assertEquals(0, ci.lineCount());
        assertEquals(0, ci.cp().length);
    }

    @Test
    void utf16WithStrayTrailingByte() {
        // "a\nb" in UTF-16LE plus one stray byte: the size is odd, so no trailing empty line.
        byte[] b = Arrays.copyOf("a\nb".getBytes(StandardCharsets.UTF_16LE), 7);
        b[6] = 0x41;
        var lb = new LineBreaks.Utf16(false);
        long[] starts = expectedStarts(b, 2, false);
        var seg = MemorySegment.ofArray(b);
        for (long chunk : CHUNK_SIZES) {
            var idx = new ChunkedLineIndex(seg, lb, chunksOf(seg, lb, chunk), true);
            assertEquals(starts.length, idx.lineCount(), "chunk=" + chunk);
            for (int j = 0; j < starts.length; j++) {
                assertEquals(starts[j], idx.lineToOffset(j), "chunk=" + chunk + " line=" + j);
            }
            for (long off = 0; off <= b.length; off++) {
                assertEquals(lineOf(starts, off), idx.offsetToLine(off), "chunk=" + chunk + " off=" + off);
            }
        }
    }

    // ------------------------------------------------------------ plumbing

    private interface CaseBody {
        void run(String ctx, MemorySegment seg, Enc enc, long[] starts, long chunk);
    }

    private static void forEachCase(CaseBody body) {
        for (Enc enc : ENCODINGS) {
            for (String text : texts()) {
                byte[] bytes = text.getBytes(enc.cs());
                long[] starts = expectedStarts(bytes, enc.lb().unit(), enc.be());
                MemorySegment seg = MemorySegment.ofArray(bytes);
                for (long chunk : CHUNK_SIZES) {
                    String ctx = enc.name() + " len=" + text.length() + " chunk=" + chunk;
                    body.run(ctx, seg, enc, starts, chunk);
                }
            }
        }
    }
}
