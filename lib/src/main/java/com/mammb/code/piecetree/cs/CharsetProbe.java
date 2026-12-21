package com.mammb.code.piecetree.cs;

import java.util.List;

public interface CharsetProbe {

    /// Advances the state machine with one word.
    ///
    /// @param word 8 bytes read in big-endian order
    /// @param offset byte offset of the word in the stream, or -1 if unknown
    /// @return {@code true} if this charset remains viable
    boolean feed(long word, long offset);

    double confidence();

    /// Byte offsets of undecodable sequences. Empty unless recording is enabled.
    default List<Long> missOffsets() {
        return List.of();
    }

}
