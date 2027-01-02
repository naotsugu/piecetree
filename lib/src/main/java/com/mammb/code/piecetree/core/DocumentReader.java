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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
            ChunkIndex index = buildChunkIndex(scan, 0, chunkTo(scan, 0, chunkSize), est);
            if (fmt.asciiUnit() != est.unit()) {
                // wider code unit: redo the head chunk with the estimated charset
                scan = SegmentScan.of(seg, est.charset());
                est = CharsetEstimateFeeder.of(est.charset());
                index = buildChunkIndex(scan, 0, chunkTo(scan, 0, chunkSize), est);
            }


            if (index.end() == seg.byteSize()) {
                var lineIndex = new ChunkedLineIndex(index.end(), new ChunkIndex[] { index },
                    true, scan.hasTrailingEmpty(), scan::nextEol);
                return new BasicDocument(arena, seg, lineIndex, est.charset(), fmt.bom());

            } else {
                var lineIndex = new ChunkedLineIndex(index.end(), new ChunkIndex[] { index },
                    false, false, scan::nextEol
                );
                var doc = new LoadingDocument(arena, seg, lineIndex, est.charset(), fmt.hasBom());
                long[] bounds = bounds(scan, index.end(), chunkSize);
                ChunkIndex[] chunks = new ChunkIndex[bounds.length];
                chunks[0] = index;
                SegmentScan segScan = scan;
                List<Future<ChunkIndex>> futures = buildChunkIndex(executor, scan, bounds);
                Thread.ofVirtual().name("collect-chunk").start(() -> {
                    try {
                        for (int i = 0; i < futures.size(); i++) {
                            chunks[i + 1] = futures.get(i).get();
                        }
                        var fullIndex = new ChunkedLineIndex(
                            seg.byteSize(),
                            chunks,
                            true,
                            segScan.hasTrailingEmpty(),
                            segScan::nextEol
                        );
                        doc.loaded(fullIndex);

                    } catch (Throwable t) {
                        // TODO notify failure (or nothing if cancelled by close())
                    } finally {
                        futures.forEach(f -> f.cancel(true));
                    }
                });

                return doc;
            }


        } catch (Throwable t) {
            arena.close();
            throw new RuntimeException(t);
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

    private static List<Future<ChunkIndex>> buildChunkIndex(ExecutorService executor, SegmentScan scan, long[] bounds) {
        List<Future<ChunkIndex>> futures = new ArrayList<>();
        for (int i = 0; i < bounds.length - 1; i++) {
            long from = bounds[i];
            long to = bounds[i + 1];
            Future<ChunkIndex> future = executor.submit(() ->
                buildChunkIndex(scan, from, to, null)
            );
            futures.add(future);
        }
        return futures;
    }

    private static ChunkIndex buildChunkIndex(SegmentScan scan, long from, long to, Feeder feeder) {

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

    /// build chunk bounds
    private static long[] bounds(SegmentScan scan, long head, long chunkSize) {
        int n = (int) Math.max(1, (scan.segmentSize() + chunkSize - 1) / chunkSize);
        long[] bounds = new long[n];
        bounds[0] = head;
        for (int i = 1; i < bounds.length; i++) {
            bounds[i] = chunkTo(scan, bounds[i - 1], chunkSize);
            if (bounds[i] == scan.segmentSize()) {
                if (i + 1 < bounds.length) {
                    bounds = Arrays.copyOf(bounds, i + 1);
                }
                break;
            }
        }
        return bounds;
    }

    private static long chunkTo(SegmentScan scan, long from, long chunkSize) {
        if ((from + chunkSize) >= scan.segmentSize()) return scan.segmentSize();
        long to = scan.nextEol(from + chunkSize);
        if (to < 0) to = scan.segmentSize();
        return to;
    }

}
