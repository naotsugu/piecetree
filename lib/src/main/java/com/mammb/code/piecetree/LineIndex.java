package com.mammb.code.piecetree;

public interface LineIndex {

    /// Byte offset where the given line starts.
    long lineToOffset(long line);

    /// Line number containing the given byte offset.
    long offsetToLine(long offset);

    /// Total number of lines.
    long lineCount();

}
