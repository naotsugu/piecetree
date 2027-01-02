package com.mammb.code.piecetree.core;

import java.util.List;

/// One undo step: bytes [offset, offset + insertedLen) replaced bytes that were {@code removed}.
public record Edit(long offset, List<Piece> removed, List<Piece> inserted) {
    long removedLen() { return sum(removed); }
    long insertedLen() { return sum(inserted); }
    private static long sum(List<Piece> l) {
        long s = 0;
        for (Piece p : l) s += p.length();
        return s;
    }
}
