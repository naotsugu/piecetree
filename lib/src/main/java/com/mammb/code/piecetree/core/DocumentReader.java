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
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DocumentReader {

    /// Chunk size : 16 MiB
    public static final long DEFAULT_CHUNK = 16L << 20;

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
            TextFormat fmt = TextSniffer.sniff(seg)
                .orElse(TextFormat.undef());

            CharsetEstimateFeeder estimator = (fmt.charset() == null)
                ? new CharsetEstimateFeeder()
                : null;

            var nextLf = MemorySegments.nextLf(seg, fmt.charset());
            var countLf = MemorySegments.countLf(seg, fmt.charset(), estimator);
            var nextSt = MemorySegments.nextLfUntil(seg, fmt.charset(), ChunkedLineIndex.STRIDE, estimator);

            long chunkTo = nextLf.apply(0, DEFAULT_CHUNK);
            if (chunkTo > -1) chunkTo += fmt.asciiUnit();

            ChunkIndex index = buildChunkIndex(0, chunkTo, fmt.asciiUnit(), nextSt, countLf);

            Charset charset = (estimator != null)
                ? estimator.charset()
                : fmt.charset();
            if (estimator != null && fmt.asciiUnit() != estimator.unit()) {
                index = buildChunkIndex(0, chunkTo, fmt.asciiUnit(),
                    MemorySegments.countLf(seg, charset),
                    MemorySegments.nextLfUntil(seg, charset, ChunkedLineIndex.STRIDE));
            }

            if (index.end() == seg.byteSize()) {
                return new BasicDocument(arena, seg, charset, fmt.hasBom());
            } else {
                // TODO async build
                return new LoadingDocument(arena, seg, charset, fmt.hasBom());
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

    private static ChunkIndex buildChunkIndex(long from, long to, int unit,
            MemorySegments.Scan nextSt, MemorySegments.Scan countLf) {

        long bound = from / unit / ChunkedLineIndex.STRIDE + 1;
        long[] cp = new long[(int) Math.min(bound, 1 << 16)];

        int cpCount = 0;
        long lines = 0;
        long offset = 0;
        while (true) {
            if (cpCount == cp.length) cp = Arrays.copyOf(cp, cp.length * 2);
            cp[cpCount++] = offset;
            offset = nextSt.apply(offset, to);
            if (offset < 0) {
                lines += countLf.apply(cp[Math.max(0, cpCount - 2)], to);
                break;
            }
            offset += unit;
            lines += ChunkedLineIndex.STRIDE;
        }

        return new ChunkIndex(0, bound, lines,
            cpCount == cp.length ? cp : Arrays.copyOf(cp, cpCount));

    }


}
