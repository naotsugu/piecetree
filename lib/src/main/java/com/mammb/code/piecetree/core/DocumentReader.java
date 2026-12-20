package com.mammb.code.piecetree.core;

import com.mammb.code.piecetree.cs.TextFormat;
import com.mammb.code.piecetree.cs.TextSniffer;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class DocumentReader {

    /// Chunk size : 16 MiB
    public static final long DEFAULT_CHUNK = 16L << 20;


    public void open(Path path) {

        Arena arena = Arena.ofShared();
        MemorySegment seg;
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.READ)) {
            seg = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size(), arena);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        TextFormat fmt = TextSniffer.sniff(seg)
            .orElse(TextFormat.undef());

    }


}
