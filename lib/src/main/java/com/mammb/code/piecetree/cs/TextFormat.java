package com.mammb.code.piecetree.cs;

import java.lang.foreign.MemorySegment;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.Optional;

/// Immutable text format.
/// @param charset the charset
///  Uses `UTF-16BE`/`UTF-16LE` instead of `UTF-16` (to avoid BOM handling),
///  and `UTF-32BE`/`UTF-32LE` instead of `UTF-32` for consistency.
/// @param asciiUnit the minimum code-unit size in bytes (1, 2, or 4).
///  Values other than 1 trigger an abort of single-byte newline scanning once resolved.
public record TextFormat(int bomSize, Charset charset, int asciiUnit) {

    public enum Endian { NA, LE, BE }

    /// Returns whether a BOM is present.
    public boolean hasBom() {
        return bomSize > 0;
    }

    /// Returns the BOM bytes, or an empty array if no BOM is present.
    public byte[] bom() {
        if (!hasBom()) return new byte[0];
        var cs = charset();
        if (cs == null) return new byte[0];
        return switch (cs.name().toUpperCase(Locale.ROOT)) {
            case "UTF-8"                      -> new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
            case "UTF-16", "UTF-16BE"         -> new byte[] { (byte) 0xFE, (byte) 0xFF };
            case "UTF-16LE", "X-UTF-16LE-BOM" -> new byte[] { (byte) 0xFF, (byte) 0xFE };
            case "UTF-32", "UTF-32BE", "X-UTF-32BE-BOM"
                                              -> new byte[] { (byte) 0x00, (byte) 0x00, (byte) 0xFE, (byte) 0xFF };
            case "UTF-32LE", "X-UTF-32LE-BOM" -> new byte[] { (byte) 0xFF, (byte) 0xFE, (byte) 0x00, (byte) 0x00 };
            case "GB18030"                    -> new byte[] { (byte) 0x84, (byte) 0x31, (byte) 0x95, (byte) 0x33 };
            default -> new byte[0];
        };
    }

    /// Returns the byte order derived from [#charset()], or [Endian#NA] if `charset()` is `null`.
    public Endian endian() {
        var cs = charset();
        if (cs == null) return Endian.NA;
        return switch (cs.name()) {
            case "UTF-16LE", "UTF-32LE", "X-UTF-16LE-BOM", "X-UTF-32LE-BOM" -> Endian.LE;
            default -> Endian.BE;
        };
    }

    /// Detects the text format from the leading bytes of a [MemorySegment].
    public static Optional<TextFormat> sniff(MemorySegment seg) {
        return TextSniffer.sniff(seg);
    }

    public static TextFormat undef() {
        return new TextFormat(0, null, 1);
    }

}
