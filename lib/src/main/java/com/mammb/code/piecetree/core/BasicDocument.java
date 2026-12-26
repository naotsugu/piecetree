package com.mammb.code.piecetree.core;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;

// TODO
public class BasicDocument implements Document {
    public BasicDocument(Arena arena, MemorySegment seg, LineIndex lineIndex, Charset charset, boolean hasBom) {
    }

    @Override
    public void close() throws Exception {

    }
}
