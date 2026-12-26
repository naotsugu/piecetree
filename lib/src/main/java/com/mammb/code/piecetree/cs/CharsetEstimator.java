package com.mammb.code.piecetree.cs;

import java.nio.charset.Charset;
import java.util.List;

public class CharsetEstimator {

    /// Result of charset detection.
    /// @param charset the detected charset
    /// @param confidence the confidence score in the range {@code 0.0..1.0}
    /// @param asciiUnit the minimum code-unit size in bytes (1, 2, or 4)
    public record CharsetGuess(Charset charset, double confidence, int asciiUnit) { }

    public enum EstimateState {
        /// Multiple candidates remain
        CONTINUE,
        /// Resolved minimum code-unit size (Multiple candidates remain yet)
        RESOLVED_ASCII_UNIT,
        /// Estimated
        DONE,
    }

    private final List<CharsetProbe> candidates;
    private final Charset fallbackCharset;
    private final long maxDetectionBytes;

    public CharsetEstimator(List<CharsetProbe> candidates, Charset fallbackCharset, long maxDetectionBytes) {
        this.candidates = candidates;
        this.fallbackCharset = fallbackCharset;
        this.maxDetectionBytes = maxDetectionBytes;
    }

    public static CharsetEstimator of() {
        return null;
    }

    public boolean feed(long word, long offset, long totalSize) {
        return true;
    }
    public Charset charset() {
        return null;
    }

}
