package com.mammb.code.piecetree.cs;

public interface CharsetProbe {

    /// Advances the state machine with a single unsigned byte.
    /// @param unsignedByte byte value in {@code 0..255}
    /// @param offset byte offset in the stream
    /// @return {@code true} if this charset remains viable, or {@code false} if an invalid byte eliminates it
    boolean feed(int unsignedByte, long offset);

    double confidence();

}
