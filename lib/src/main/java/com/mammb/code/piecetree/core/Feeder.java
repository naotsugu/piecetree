package com.mammb.code.piecetree.core;

public interface Feeder {
    void feed(long word, int length, long offset, long total);
    default void feed(long word, long offset, long total) {
        feed(word, 8, offset, total);
    }
}
