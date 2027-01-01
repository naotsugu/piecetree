package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.CharsetEstimator;
import java.nio.charset.Charset;
import java.util.Locale;

public interface CharsetEstimateFeeder extends Feeder {

    /// Feeds the next word of the stream.
    /// @param word little-endian word
    /// @param length valid bytes length of word
    @Override
    void feed(long word, int length, long offset, long total);

    /// Best charset so far; UTF-8 when no candidate is left. Stable once the head chunk has been fed.
    Charset charset();

    /// Code-unit width (1, 2 or 4 bytes) of {@link #charset()}. The line index is built with this width,
    /// so it must be read from the same state as {@link #charset()}.
    default int unit() {
        return unit(charset());
    }

    static CharsetEstimateFeeder of(Charset charset) {
        return (charset != null)
            ? definite(charset)
            : new CharsetEstimateFeederImpl();
    }

    private static CharsetEstimateFeeder definite(Charset charset) {
        record Definite(Charset charset, int unit) implements CharsetEstimateFeeder {
            @Override public void feed(long word, int length, long offset, long total) { }
        }
        return new Definite(charset, unit(charset));
    }

    class CharsetEstimateFeederImpl implements CharsetEstimateFeeder {
        /// The logger.
        private static final System.Logger log = System.getLogger(CharsetEstimateFeederImpl.class.getName());
        /// The charset estimator.
        private final CharsetEstimator estimator;
        /// next expected offset
        private long expected;

        public CharsetEstimateFeederImpl() {
            this.estimator = CharsetEstimator.of();
        }

        @Override
        public void feed(long word, int length, long offset, long total) {
            if (expected != offset)
                log.log(System.Logger.Level.WARNING, "Expected " + expected + " but got " + offset + " bytes");
            estimator.feed(word, length, offset, total);
            expected = offset + length;
        }

        @Override
        public Charset charset() {
            return estimator.charset();
        }
    }

    static int unit(Charset cs) {
        if (cs == null) return 1;
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE", "UTF-16LE", "X-UTF-16LE-BOM" -> 2;
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM", "UTF-32LE", "X-UTF-32LE-BOM" -> 4;
            default -> 1;
        };
    }

}
