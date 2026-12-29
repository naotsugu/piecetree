package com.mammb.code.piecetree.core;

import java.nio.charset.Charset;
import java.util.Locale;

public interface CharsetEstimateFeeder extends Feeder {

    @Override
    void feed(long word, int length, long offset, long total);

    Charset charset();

    int unit();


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

        @Override
        public void feed(long word, int length, long offset, long total) {
            // TODO
        }

        @Override
        public Charset charset() {
            // TODO
            return null;
        }

        @Override
        public int unit() {
            // TODO
            return 1;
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
