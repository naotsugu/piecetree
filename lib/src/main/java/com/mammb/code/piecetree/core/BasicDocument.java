package com.mammb.code.piecetree.core;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

public class BasicDocument implements Document {

    private final Arena arena;
    private final MemorySegment seg;
    private volatile LineIndex lineIndex;
    private final Charset charset;
    private final int unit;
    private final byte[] bom;
    private final SegmentScan scan;

    public BasicDocument(Arena arena, MemorySegment seg, LineIndex lineIndex, Charset charset, byte[] bom) {
        this.arena = arena;
        this.seg = seg;
        this.lineIndex = lineIndex;
        this.charset = charset;
        this.bom = bom;
        this.scan = SegmentScan.of(seg, charset);
        this.unit = scan.unit();
    }

    /**
     * Decodes up to {@code maxLines} lines starting at the given line start. At most {@code maxBytes}
     * bytes are read, so a multi-hundred-MB single line cannot blow up the viewport; the cut may
     * split a character, which then shows as U+FFFD at the very end of the view.
     */
    public String readLines(long lineStartOffset, int maxLines, int maxBytes) {
        long size = seg.byteSize();
        long start = lineStartOffset == 0 ? bom.length : lineStartOffset;     // hide the BOM
        long end = start;
        for (int lines = 0; end < size && lines < maxLines && end - start < maxBytes; lines++) {
            end = scan.nextEol(end);;
        }
        end = Math.min(end, start + maxBytes);
        end -= (end - start) % unit;
        byte[] bytes = seg.asSlice(start, end - start).toArray(JAVA_BYTE);
        return new String(bytes, charset);
    }

    @Override
    public void close() throws Exception {
        arena.close();
    }
}
