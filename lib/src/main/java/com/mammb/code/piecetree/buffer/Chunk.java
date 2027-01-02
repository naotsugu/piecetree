package com.mammb.code.piecetree.buffer;

import java.lang.foreign.MemorySegment;

public class Chunk {
    final byte[] data;
    final MemorySegment seg;
    final long start;          // offset of data[0] in the buffer's address space
    final long lfAtStart;      // LFs in all earlier chunks
    int used;
    long lfLocal;              // LFs inside this chunk so far
    long[] cp = new long[8];   // cp[i] = local offset right after the ((i + 1) * stride)-th LF
    int cpn;

    Chunk(int capacity, long start, long lfAtStart) {
        this.data = new byte[capacity];
        this.seg = MemorySegment.ofArray(data);
        this.start = start;
        this.lfAtStart = lfAtStart;
    }
}
