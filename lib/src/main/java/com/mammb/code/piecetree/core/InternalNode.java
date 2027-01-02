package com.mammb.code.piecetree.core;

import java.util.Arrays;

public class InternalNode extends Node {

    final Node[] child; // payload: child subtree

    InternalNode(int slots) { super(slots); child = new Node[slots]; }

    Node child(int i) { return child[i]; }

    void setChild(int i, Node c) { child[i] = c; refresh(i); }

    /// Re-reads the weight of entry i from its child (call after the child changed).
    void refresh(int i) {
        bytes[i] = child[i].sumBytes();
        lfs[i] = child[i].sumLfs();
    }

    @Override
    Node empty() { return new InternalNode(bytes.length); }

    @Override
    void shiftPayloadRight(int i, int tail) { System.arraycopy(child, i, child, i + 1, tail); }

    @Override
    void movePayload(Node to, int from, int n) {
        System.arraycopy(child, from, ((InternalNode) to).child, 0, n);
        Arrays.fill(child, from, from + n, null);
    }
}
