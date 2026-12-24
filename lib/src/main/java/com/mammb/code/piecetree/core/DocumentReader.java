package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.TextFormat;
import com.mammb.code.piecetree.cs.TextSniffer;
import com.mammb.code.piecetree.core.ChunkedLineIndex.ChunkIndex;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DocumentReader {

    /// Chunk size : 16 MiB
    public static final long DEFAULT_CHUNK = 16L << 20;
    private static final long WINDOW = 4L << 20; // multiple of 8 (SWAR word size)
    private static final ValueLayout.OfLong LE_LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final ExecutorService executor;
    private final long chunkSize;

    public DocumentReader() {
        this.chunkSize = DEFAULT_CHUNK;
        this.executor = Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() - 1));
    }

    public Document open(Path path) {

        Arena arena = Arena.ofShared();
        try {
            MemorySegment seg = map(path, arena);
            TextFormat fmt = TextSniffer.sniff(seg).orElse(TextFormat.undef());

            LineBreaks lb = LineBreaks.of(fmt.charset());
            int n = (int) Math.max(1, (seg.byteSize() + chunkSize - 1) / chunkSize);
            if (n == 1) {
                var chunkIndex = indexChunk(seg, lb, 0, boundary(seg, lb, chunkSize));

                // TODO full sync
                return new BasicDocument(arena, seg, fmt.charset(), fmt.hasBom());
            } else {
                // TODO sync proc chunks[0]
                var loadingDoc = new LoadingDocument(arena, seg, fmt.charset());
                // TODO async chunks[1..n] if complete -> loadingDoc.notify(COMPLETE, new BasicDocument(arena, seg))
                return loadingDoc;
            }

        } catch (Throwable t) {
            arena.close();
            throw t;
        }
    }

    private static MemorySegment map(Path path, Arena arena) {
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.READ)) {
            return (ch.size() == 0)
                ? MemorySegment.NULL
                : ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size(), arena);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }


    /// Indexes the lines that start in [s, e); both bounds are line starts (or EOF).
    static ChunkIndex indexChunk(MemorySegment seg, LineBreaks lb, long s, long e) {
        int u = lb.unit();
        // Every line takes at least one unit, which bounds the checkpoint count.
        long bound = (e - s) / u / ChunkedLineIndex.STRIDE + 1;
        long[] cp = new long[(int) Math.min(bound, 1 << 16)];
        int cpCount = 0;
        long lines = 0;
        long lineStart = s;
        while (lineStart < e) {
            if (lines % ChunkedLineIndex.STRIDE == 0) {
                if (Thread.interrupted()) throw new CancellationException();
                if (cpCount == cp.length) cp = Arrays.copyOf(cp, cp.length * 2);
                cp[cpCount++] = lineStart;
            }
            lines++;
            long lf = findLf(seg, lb, lineStart, e);
            lineStart = (lf < 0) ? e : lf + u;       // an unterminated last line ends at e
        }
        return new ChunkIndex(s, e, lines, cpCount == cp.length ? cp : Arrays.copyOf(cp, cpCount));
    }

    /// First line start at or after {@code offset}; a line start exactly at offset counts.
    /// {@code offset} must be unit-aligned (chunk offsets are multiples of DEFAULT_CHUNK).
    static long boundary(MemorySegment seg, LineBreaks lb, long offset) {
        long size = seg.byteSize();
        if (offset <= 0) return 0;
        if (offset >= size) return size;
        int u = lb.unit();
        long lf = findLf(seg, lb, offset - u, size);   // the LF may be the unit just before offset
        return (lf < 0) ? size : lf + u;
    }

    /// lb.next() in bounded windows so that a huge single line can still be canceled.
    static long findLf(MemorySegment seg, LineBreaks lb, long from, long to) {
        for (long p = from; p < to; ) {
            long q = Math.min(to, p + WINDOW);
            long lf = lb.next(seg, p, q);
            if (lf >= 0) return lf;
            p = q;
            if (p < to && Thread.interrupted())
                throw new CancellationException();
        }
        return -1;
    }

}
