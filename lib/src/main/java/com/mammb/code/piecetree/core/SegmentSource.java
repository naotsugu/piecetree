package com.mammb.code.piecetree.core;

public interface SegmentSource {
    /// Get a word bytes as little endian
    long get(long offset);
}
