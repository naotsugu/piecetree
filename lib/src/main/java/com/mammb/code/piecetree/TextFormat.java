package com.mammb.code.piecetree;

import com.mammb.code.piecetree.impl.TextSniffer;
import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;
import java.util.Optional;

/// Describes the encoding metadata (BOM, charset, and ASCII byte unit) of a text source.
public interface TextFormat {

    enum Endian { NA, LE, BE }

    /// Returns the BOM bytes, or an empty array if no BOM is present.
    byte[] bom();

    /// Returns the charset.
    /// Uses `UTF-16BE`/`UTF-16LE` instead of `UTF-16` (to avoid BOM handling),
    /// and `UTF-32BE`/`UTF-32LE` instead of `UTF-32` for consistency.
    Charset charset();

    /// Returns whether a BOM is present.
    default boolean hasBom() {
        return bom() != null && bom().length > 0;
    }

    /// Returns the byte order derived from [#charset()], or [Endian#NA] if `charset()` is `null`.
    default Endian endian() {
        var cs = charset();
        if (cs == null) return Endian.NA;
        return switch (cs.name()) {
            case "UTF-16LE", "UTF-32LE", "X-UTF-16LE-BOM", "X-UTF-32LE-BOM" -> Endian.LE;
            default -> Endian.BE;
        };
    }

    /// Returns the byte width of an ASCII character.
    int asciiUnit();

    /// Detects the text format from the leading bytes of a [MemorySegment].
    static Optional<TextFormat> sniff(MemorySegment seg) {
        return TextSniffer.sniff(seg);
    }

}
