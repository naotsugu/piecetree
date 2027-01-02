package com.mammb.code.piecetree.core;

public class LeafNode extends Node {
    final long[] start;                         // payload: offset of the bytes inside the store
    final long[] lfBefore;                      // payload: LF units in the store before 'start'
    final boolean[] append;                     // payload: false = ORIGINAL, true = ADDED

    LeafNode(int slots) {
        super(slots);
        start = new long[slots];
        lfBefore = new long[slots];
        append = new boolean[slots];
    }

    Piece piece(int i) {
        return new Piece(append[i], start[i], bytes[i], lfs[i], lfBefore[i]);
    }

    void setPiece(int i, Piece p) {
        append[i] = p.append();
        start[i] = p.start();
        lfBefore[i] = p.lfBefore();
        bytes[i] = p.length();
        lfs[i] = p.lfCount();
    }

    @Override
    Node empty() { return new LeafNode(bytes.length); }

    @Override
    void shiftPayloadRight(int i, int tail) {
        System.arraycopy(start, i, start, i + 1, tail);
        System.arraycopy(lfBefore, i, lfBefore, i + 1, tail);
        System.arraycopy(append, i, append, i + 1, tail);
    }

    @Override
    void movePayload(Node to, int from, int n) {
        LeafNode r = (LeafNode) to;
        System.arraycopy(start, from, r.start, 0, n);
        System.arraycopy(lfBefore, from, r.lfBefore, 0, n);
        System.arraycopy(append, from, r.append, 0, n);
    }
}
