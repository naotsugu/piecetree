package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.CharsetEstimator;
import java.nio.charset.Charset;
import java.util.Locale;

public class CharsetEstimateFeeder implements Feeder {

    private final CharsetEstimator estimator;

    public CharsetEstimateFeeder(CharsetEstimator estimator) {
        this.estimator = estimator;
    }

    public CharsetEstimateFeeder() {
        this(null);
    }

    @Override
    public void feed(long word, long offset, long total) {

    }

    public Charset charset() {
        return null;
    }

    public int unit() {
        return unit(charset());
    }

    private static int unit(Charset cs) {
        if (cs == null) return 1;
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-16", "UTF-16BE", "UTF-16LE", "X-UTF-16LE-BOM" -> 2;
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM", "UTF-32LE", "X-UTF-32LE-BOM" -> 4;
            default -> 1;
        };
    }
}
