package com.mammb.code.piecetree.core;

import javax.swing.text.Segment;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import static java.lang.foreign.ValueLayout.JAVA_LONG_UNALIGNED;

public class ScanningSegment implements SegmentSource {

    private static final ValueLayout.OfLong LE_LONG  = JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final MemorySegment seg;

    public ScanningSegment(MemorySegment seg) {
        this.seg = seg;
    }

    @Override
    public long get(long offset) {
        long word = seg.get(LE_LONG, offset);
        consume(word, offset);
        return word;
    }

    protected void consume(long word, long offset) {

    }

}
