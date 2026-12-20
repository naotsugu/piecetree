package com.mammb.code.piecetree.cs;

public final class Utf32Probe implements CharsetProbe {
    @Override
    public boolean feed(int unsignedByte, long offset) {
        return false;
    }

    @Override
    public double confidence() {
        return 0;
    }
}
