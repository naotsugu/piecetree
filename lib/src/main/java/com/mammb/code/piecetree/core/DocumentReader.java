package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.TextFormat;
import com.mammb.code.piecetree.cs.TextSniffer;
import com.mammb.code.piecetree.core.ChunkedLineIndex.ChunkIndex;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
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

            long chunkTo = nextLf.apply(chunkSize, seg.byteSize());
            if (chunkTo > -1) chunkTo += fmt.asciiUnit();
            ChunkIndex index = buildChunkIndex(0, chunkTo, fmt.asciiUnit(), nextSt, countLf);

            Charset charset = (estimator != null) ? estimator.charset() : fmt.charset();
            int unit = (estimator != null) ? estimator.unit() : fmt.asciiUnit();
            if (estimator != null && fmt.asciiUnit() != unit) {
                nextLf = MemorySegments.nextLf(seg, charset);
                chunkTo = nextLf.apply(chunkSize, seg.byteSize());
                if (chunkTo > -1) chunkTo += fmt.asciiUnit();
                index = buildChunkIndex(0, chunkTo, unit,
                    MemorySegments.nextLfUntil(seg, charset, ChunkedLineIndex.STRIDE),
                    MemorySegments.countLf(seg, charset));
            }

            if (index.end() == seg.byteSize()) {
                var lineIndex = new ChunkedLineIndex(
                    MemorySegments.nextLf(seg, charset),
                    seg.byteSize(), unit, new ChunkIndex[] {index}, true);
                return new BasicDocument(arena, seg, lineIndex, charset, fmt.hasBom());
            } else {
                // load async
                var lineIndex = new ChunkedLineIndex(
                    MemorySegments.nextLf(seg, charset),
                    seg.byteSize(), unit, new ChunkIndex[] {index}, false);
                var doc = new LoadingDocument(arena, seg, lineIndex, charset, fmt.hasBom());
                // TODO async build
                return doc;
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

    private static ChunkIndex buildChunkIndex(long from, long to, int unit, Scan nextSt, Scan countLf) {

        long bound = (to - from) / unit / ChunkedLineIndex.STRIDE + 1;
        long[] cp = new long[(int) Math.min(bound, 1 << 16)];

        int cpCount = 0;
        long lines = 0;
        long offset = from;
        while (offset < to) {
            if (cpCount == cp.length) {
                cp = Arrays.copyOf(cp, cp.length * 2);
            }
            cp[cpCount++] = offset;
            offset = nextSt.apply(offset, to);
            if (offset < 0) {
                lines += countLf.apply(cp[Math.max(0, cpCount - 2)], to);
                break;
            }
            offset += unit;
            lines += ChunkedLineIndex.STRIDE;
        }

        return new ChunkIndex(from, to, lines,
            cpCount == cp.length ? cp : Arrays.copyOf(cp, cpCount));

    }

}
