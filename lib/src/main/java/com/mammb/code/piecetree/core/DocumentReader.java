package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.TextFormat;
import com.mammb.code.piecetree.cs.TextSniffer;
import com.mammb.code.piecetree.core.ChunkedLineIndex.ChunkIndex;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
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
            TextFormat fmt = TextSniffer.sniff(seg).orElse(TextFormat.undef());

            SegmentScan scan = SegmentScan.of(seg, fmt.charset());
            CharsetEstimateFeeder est = CharsetEstimateFeeder.of(fmt.charset());
            ChunkIndex index = buildChunkIndex(0, 0, chunkSize, scan, est);
            if (fmt.asciiUnit() != est.unit()) {
                // rerun
                scan = SegmentScan.of(seg, est.charset());
                est = CharsetEstimateFeeder.of(est.charset());
                index = buildChunkIndex(0, 0, chunkSize, scan, est);
            }

            if (index.end() == seg.byteSize()) {
                var lineIndex = new ChunkedLineIndex(
                    index.end(),
                    new ChunkIndex[] { index },
                    true,
                    scan.hasTrailingEmpty(),
                    scan::nextEol
                );
                return new BasicDocument(arena, seg, lineIndex, est.charset(), fmt.hasBom());
            } else {
                // TODO
                return null;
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

    private static ChunkIndex buildChunkIndex(
            long from, int chunkIndex, long chunkSize, SegmentScan scan, Feeder feeder) {

        long to = scan.nextEol(from + (chunkIndex + 1) * chunkSize);
        if (to < 0) to = scan.segmentSize();

        long bound = (to - from) / scan.unit() / ChunkedLineIndex.STRIDE + 1;
        long[] cp = new long[(int) Math.min(bound, 1 << 16)];

        int cpCount = 0;
        long lines = 0;
        long offset = from;
        while (offset < to) {
            if (cpCount == cp.length) {
                cp = Arrays.copyOf(cp, cp.length * 2);
            }
            cp[cpCount++] = offset;
            long next = scan.nextEol(offset, to, ChunkedLineIndex.STRIDE, feeder);
            if (next < 0 || next >= to) {
                lines += scan.countLines(offset, to);
                break;
            }
            offset = next;
            lines += ChunkedLineIndex.STRIDE;
        }

        return new ChunkIndex(from, to, lines,
            (cpCount == cp.length) ? cp : Arrays.copyOf(cp, cpCount));
    }

}
