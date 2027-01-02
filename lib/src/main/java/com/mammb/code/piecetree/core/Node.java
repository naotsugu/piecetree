package com.mammb.code.piecetree.core;

/**
 * A sequence of {@code count} weighted entries. Arrays have {@code cap + 2} slots because an
 * operation may overfill a node by up to two entries before it is split.
 */
public abstract class Node {
    int count;
    final long[] bytes;     // weight: bytes covered by entry i (Internal: its subtree, Leaf: the piece)
    final long[] lfs;       // weight: LF units covered by entry i

    Node(int slots) {
        bytes = new long[slots];
        lfs = new long[slots];
    }

    final long sumBytes() {
        long s = 0;
        for (int i = 0; i < count; i++) {
            s += bytes[i];
        }
        return s;
    }

    final long sumLfs() {
        long s = 0;
        for (int i = 0; i < count; i++) {
            s += lfs[i];
        }
        return s;
    }

    /// Opens a free slot at index i; weights and payload shift right.
    final void insertSlot(int i) {
        int tail = count - i;
        if (tail > 0) {
            System.arraycopy(bytes, i, bytes, i + 1, tail);
            System.arraycopy(lfs, i, lfs, i + 1, tail);
            shiftPayloadRight(i, tail);
        }
        count++;
    }

    /// Moves the upper half of the entries into a new right sibling and returns it.
    final Node splitHalf() {
        int keep = (count + 1) >>> 1, mv = count - keep;
        Node right = empty();
        System.arraycopy(bytes, keep, right.bytes, 0, mv);
        System.arraycopy(lfs, keep, right.lfs, 0, mv);
        movePayload(right, keep, mv);
        right.count = mv;
        count = keep;
        return right;
    }

    // The base class owns the weights; subclasses own the payload.
    abstract Node empty();
    abstract void shiftPayloadRight(int i, int tail);
    abstract void movePayload(Node to, int from, int n);

}
