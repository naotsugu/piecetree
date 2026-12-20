package com.mammb.code.piecetree.core;

/// Sparse line index over the immutable original file.
public interface LineIndex {

    /// Byte offset where the given line starts.
    long lineToOffset(long line);

    /// Line number containing the given byte offset.
    long offsetToLine(long offset);

    /// Total number of lines.
    long lineCount();

}
