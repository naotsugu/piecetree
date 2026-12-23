package com.mammb.code.piecetree.cs;

import java.util.List;

public interface CharsetProbe {

    /// Advances the state machine with up to eight bytes.
    ///
    /// @param word the bytes read in big-endian order; only the first {@code length} bytes
    ///             (the most significant ones) are used
    /// @param length number of valid bytes in {@code word}, 1 to 8
    /// @param offset byte offset of the first byte in the stream, or -1 if unknown
    /// @param last {@code true} if no more bytes follow, so that a truncated sequence
    ///             at the end of the stream can be detected
    /// @return {@code true} if this charset remains viable
    boolean feed(long word, int length, long offset, boolean last);

    /// Returns how plausible it is that the bytes fed so far are encoded in this charset.
    ///
    /// - The value is in the range 0.0 to 1.0. It is a relative score, not a probability,
    ///   and is meant to be compared between probes that are still viable.
    /// - It is 0.0 if this probe has been eliminated or has seen no characters yet.
    /// - 1.0 is returned only for a confirmed BOM with no misses (Unicode probes).
    /// - Pure ASCII input is ambiguous: UTF-8 scores 0.5 and Windows-31J scores 0.4,
    ///   so that UTF-8 wins.
    ///
    /// This method has no side effects and may be called at any time.
    double confidence();

    /// Byte offsets of undecodable sequences. Empty unless recording is enabled.
    default List<Long> missOffsets() {
        return List.of();
    }

    static List<CharsetProbe> defaultProbes() {
        return List.of(new Utf8Probe(), new Utf16Probe(true), new Utf16Probe(false), new Win31JProbe());
    }

}
