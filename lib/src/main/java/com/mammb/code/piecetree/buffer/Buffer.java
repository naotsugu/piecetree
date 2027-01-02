package com.mammb.code.piecetree.buffer;

import java.lang.foreign.MemorySegment;

public interface Buffer {

    /// Number of LF code units strictly before {@code offset}.
    long lfBefore(long offset);

    /// Offset right after the n-th LF (n >= 1) of the store.
    long offsetAfterLf(long n);

    void copy(long offset, byte[] dst, int dstPos, int len);

    /// Zero-copy view of [offset, offset + len); the range must not span two internal chunks.
    MemorySegment view(long offset, long len);

}
