package com.mammb.code.piecetree.cs;

public final class Utf16Probe implements CharsetProbe {
    @Override
    public boolean feed(int unsignedByte, long offset) {
        return false;
    }

    @Override
    public double confidence() {
        return 0;
    }
}
