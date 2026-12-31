package com.mammb.code.piecetree.core;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;

// TODO
public class LoadingDocument implements Document {
    public LoadingDocument(Arena arena, MemorySegment seg, LineIndex lineIndex, Charset charset, boolean hasBom) {
    }

    void notifyLoaded(ChunkedLineIndex index) {

    }
    @Override
    public void close() throws Exception {

    }
}
