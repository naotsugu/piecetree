package com.mammb.code.piecetree.impl;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/// Detects text encoding and BOM from the leading bytes of a [MemorySegment].
///
/// Detection only inspects the leading [#WINDOW] bytes. Supported are BOMs,
/// BOM-less UTF-32/UTF-16 (ASCII-heavy UTF-16 only), and Windows-31J when the evidence is strong.
/// An empty result means "no strong evidence found"; callers are expected to fall back to
/// UTF-8 or a more detailed detector on their own.
public final class TextSniffer {

    /// Number of leading bytes inspected by the BOM-less heuristics (multiple of 4).
    static final int WINDOW = 64 * 1024;

    private static final ValueLayout.OfInt JAVA_INT_BE_UNALIGNED =
        ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    private static final ValueLayout.OfInt JAVA_INT_LE_UNALIGNED =
        ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private static final ValueLayout.OfLong JAVA_LONG_BE_UNALIGNED =
        ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    private static final Charset GB18030 =
        Charset.isSupported("GB18030") ? Charset.forName("GB18030") : null;
    private static final Charset WINDOWS_31J =
        Charset.isSupported("windows-31j") ? Charset.forName("windows-31j") : null;

    /// Minimum number of hiragana/katakana double-byte characters required to accept Windows-31J.
    /// higher values favor precision over recall.
    private static final int W31J_MIN_KANA = 4;

    /// Minimum length of a run of directly adjacent hiragana/katakana characters.
    /// Natural Japanese text almost always contains such runs, while accidental matches
    /// (e.g. MacRoman or CP437 text) usually have kana-like pairs separated by ASCII.
    private static final int W31J_MIN_KANA_RUN = 3;

    private TextSniffer() { }

    /// Detects the text format by checking BOM first, then BOM-less UTF-32 and UTF-16 heuristics.
    public static Optional<TextFormat> sniff(MemorySegment seg) {
        Optional<TextFormat> res = sniffBom(seg);
        if (res.isPresent()) {
            return res;
        }
        res = sniffUtf32(seg);
        if (res.isPresent()) {
            return res;
        }
        res = sniffUtf16(seg);
        if (res.isPresent()) {
            return res;
        }
        return sniffWindows31j(seg);
    }

    /// Detects a text format from a leading BOM (UTF-32, GB18030, UTF-8, or UTF-16).
    ///
    /// `FF FE 00 00` is ambiguous (UTF-32LE BOM, or UTF-16LE BOM followed by U+0000).
    /// UTF-32LE is intentionally preferred, as most implementations do.
    public static Optional<TextFormat> sniffBom(MemorySegment seg) {

        long n = seg.byteSize();
        if (n < 2) {
            return Optional.empty();
        }

        if (n >= 4) {
            int head = seg.get(JAVA_INT_BE_UNALIGNED, 0);

            // NOTE: this shortcut relies on UTF-32BE (0x0000FEFF) being the only supported BOM
            // that is non-negative as a signed int. Revisit it when adding a new BOM.
            if (head >= 0) {
                return head == 0x0000FEFF
                    ? Optional.of(new TextFormat(4, StandardCharsets.UTF_32BE, 4))
                    : Optional.empty();
            }

            // 4-byte BOMs (exact match)
            if (head == 0xFFFE0000) {
                return Optional.of(new TextFormat(4, StandardCharsets.UTF_32LE, 4));
            }
            if (head == 0x84319533 && GB18030 != null) {
                return Optional.of(new TextFormat(4, GB18030, 1));
            }

            // 3-byte BOM
            if ((head & 0xFFFFFF00) == 0xEFBBBF00) {
                return Optional.of(new TextFormat(3, StandardCharsets.UTF_8, 1));
            }

            // 2-byte BOMs
            int top16 = head & 0xFFFF0000;
            if (top16 == 0xFEFF0000) {
                return Optional.of(new TextFormat(2, StandardCharsets.UTF_16BE, 2));
            }
            if (top16 == 0xFFFE0000) {
                return Optional.of(new TextFormat(2, StandardCharsets.UTF_16LE, 2));
            }
            return Optional.empty();
        }

        // Fallback for 2-3 byte inputs
        int b0 = seg.get(ValueLayout.JAVA_BYTE, 0) & 0xFF;
        int b1 = seg.get(ValueLayout.JAVA_BYTE, 1) & 0xFF;
        if (n == 3 && b0 == 0xEF && b1 == 0xBB && (seg.get(ValueLayout.JAVA_BYTE, 2) & 0xFF) == 0xBF) {
            return Optional.of(new TextFormat(3, StandardCharsets.UTF_8, 1));
        }
        if (b0 == 0xFE && b1 == 0xFF) {
            return Optional.of(new TextFormat(2, StandardCharsets.UTF_16BE, 2));
        }
        if (b0 == 0xFF && b1 == 0xFE) {
            return Optional.of(new TextFormat(2, StandardCharsets.UTF_16LE, 2));
        }

        return Optional.empty();
    }

    /// Detects BOM-less UTF-32 by validating the leading [#WINDOW] bytes for BE and LE.
    ///
    /// - Inputs shorter than 16 bytes return empty.
    /// - If the whole input fits in the window, its size must be a multiple of 4;
    ///   larger inputs may have a truncated tail, which is ignored.
    /// - Every code unit must be a plausible text scalar: a Unicode scalar value that is
    ///   not a control character other than TAB, LF, CR, FF (and not U+007F...U+009F).
    ///   This rejects most binary data such as small int32 arrays.
    /// - At most 10% NUL code units are allowed (0 NULs for inputs under 40 bytes).
    /// - If the first non-NUL word is plausible as both BE and LE, BE is tried first,
    ///   then LE.
    public static Optional<TextFormat> sniffUtf32(MemorySegment seg) {

        long size = seg.byteSize();
        if (size < 16 || (size <= WINDOW && (size & 3L) != 0)) { // e.g. size % 4 != 0
            return Optional.empty();
        }

        int len = (int) Math.min(size, WINDOW); // WINDOW is a multiple of 4
        int maxNulls = (len >>> 2) / 10;
        int nulWords = 0;

        // Skip leading zero words; the first non-zero word decides which byte orders are tried
        for (int i = 0; i < len; i += 4) {
            int be = seg.get(JAVA_INT_BE_UNALIGNED, i);
            if (be == 0) {
                if (++nulWords > maxNulls) {
                    return Optional.empty();
                }
                continue;
            }
            if (isPlausibleTextScalar(be)
                && validateUtf32(seg, i + 4, len, JAVA_INT_BE_UNALIGNED, nulWords, maxNulls)) {
                return Optional.of(new TextFormat(0, StandardCharsets.UTF_32BE, 4));
            }
            if (isPlausibleTextScalar(Integer.reverseBytes(be))
                && validateUtf32(seg, i + 4, len, JAVA_INT_LE_UNALIGNED, nulWords, maxNulls)) {
                return Optional.of(new TextFormat(0, StandardCharsets.UTF_32LE, 4));
            }
            return Optional.empty();
        }

        return Optional.empty();
    }

    private static boolean validateUtf32(
        MemorySegment seg,
        int start,
        int len,
        ValueLayout.OfInt layout,
        int nulWords,
        int maxNulls) {
        for (int i = start; i < len; i += 4) {
            int cp = seg.get(layout, i);
            if (cp == 0) {
                if (++nulWords > maxNulls) {
                    return false;
                }
                continue;
            }
            if (!isPlausibleTextScalar(cp)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidScalar(int cp) {
        return Integer.compareUnsigned(cp, 0x0010FFFF) <= 0
            && (cp & 0xFFFFF800) != 0x0000D800;
    }

    /// A valid scalar that is neither a stray control character nor NUL.
    /// NUL is handled separately by the callers because a limited number of NULs is tolerated.
    private static boolean isPlausibleTextScalar(int cp) {
        if (!isValidScalar(cp)) {
            return false;
        }
        if (cp < 0x20) {
            return cp == '\t' || cp == '\n' || cp == '\r' || cp == '\f';
        }
        return cp < 0x7F || cp > 0x9F;
    }

    /// Detects BOM-less UTF-16 by checking NUL-byte parity over the leading [#WINDOW] bytes.
    ///
    /// This only recognizes ASCII-heavy text. Text dominated by non-ASCII characters
    /// (e.g. Japanese) is not detected, and ASCII-heavy text is also rejected when 2% or more
    /// of its code units have a NUL low byte (e.g. U+3000, U+0100, U+2000).
    /// If the whole input fits in the window, its size must be even; larger inputs may have
    /// a truncated tail, which is ignored.
    /// Returns [Optional#empty()] when the input does not show a clear ASCII-heavy UTF-16 pattern.
    public static Optional<TextFormat> sniffUtf16(MemorySegment seg) {
        long size = seg.byteSize();
        if (size < 8 || (size <= WINDOW && (size & 1L) != 0)) {
            return Optional.empty();
        }

        int len = (int) Math.min(size, WINDOW); // WINDOW is even
        int pairs = len >>> 1;
        // Exclusive upper bound for the minor parity: count < pairs * 0.02
        int maxMinor = (pairs + 49) / 50;
        int even = 0;
        int odd = 0;
        int i = 0;

        // Process 8 bytes at a time using carry/borrow-free SWAR zero-byte detection
        int limit8 = len & ~7;
        for (; i < limit8; i += 8) {
            long word = seg.get(JAVA_LONG_BE_UNALIGNED, i);
            long zeroFlags = ~(((word & 0x7F7F7F7F7F7F7F7FL) + 0x7F7F7F7F7F7F7F7FL) | word)
                & 0x8080808080808080L;
            if (zeroFlags != 0) {
                // Big-endian read: even byte offsets map to 0x8000..., odd to 0x0080...
                even += Long.bitCount(zeroFlags & 0x8000800080008000L);
                odd  += Long.bitCount(zeroFlags & 0x0080008000800080L);
                if (even >= maxMinor && odd >= maxMinor) {
                    return Optional.empty();
                }
            }
        }

        // Remaining bytes (< 8)
        for (; i < len; i++) {
            if (seg.get(ValueLayout.JAVA_BYTE, i) == 0) {
                if ((i & 1) == 0) even++; else odd++;
            }
        }

        if (odd * 10 > pairs * 3 && even < maxMinor) {
            return Optional.of(new TextFormat(0, StandardCharsets.UTF_16LE, 2));
        }
        if (even * 10 > pairs * 3 && odd < maxMinor) {
            return Optional.of(new TextFormat(0, StandardCharsets.UTF_16BE, 2));
        }

        return Optional.empty();
    }

    /// Detects BOM-less Windows-31J only when the evidence is strong.
    ///
    /// All of the following must hold for the leading [#WINDOW] bytes:
    ///
    /// - Every byte is structurally valid Windows-31J, with no violation at all:
    ///   ASCII (control characters other than TAB, LF, CR, FF are rejected),
    ///   half-width katakana (0xA1..0xDF), or a double-byte character
    ///   (lead 0x81..0x9F / 0xE0..0xFC, trail 0x40..0x7E / 0x80..0xFC).
    /// - At least [#W31J_MIN_KANA] hiragana/katakana double-byte characters are present.
    /// - At least [#W31J_MIN_KANA_RUN] of them occur directly adjacent to each other
    ///   (no other byte in between) at least once.
    /// - The window is not valid UTF-8.
    ///
    /// Pure ASCII, short inputs, and text without enough kana (e.g. kanji and ASCII only)
    /// return empty and are expected to be handled by a more detailed detector.
    /// This is a heuristic: legacy encodings with a similar byte structure
    /// could in theory still be misdetected, so tune the thresholds with a real corpus.
    ///
    /// If the input is larger than the window, an incomplete character at the end of the window
    /// is ignored. If the whole input fits in the window, a trailing lone lead byte is rejected.
    /// Returns empty when the `windows-31j` charset is not available in the running JVM.
    public static Optional<TextFormat> sniffWindows31j(MemorySegment seg) {
        if (WINDOWS_31J == null) {
            return Optional.empty();
        }
        long size = seg.byteSize();
        if (size < 2 * W31J_MIN_KANA) {
            return Optional.empty();
        }

        int len = (int) Math.min(size, WINDOW);
        boolean truncated = size > len; // the tail of the window may split a character
        int kana = 0;   // total number of hiragana/katakana characters
        int run = 0;    // length of the current run of adjacent kana characters
        int maxRun = 0; // longest run seen so far

        int i = 0;
        while (i < len) {
            int b = seg.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
            if (b < 0x80) {
                // Reject NUL, ESC and other control characters except TAB, LF, CR, FF
                if (b < 0x20 ? !(b == '\t' || b == '\n' || b == '\r' || b == '\f') : b == 0x7F) {
                    return Optional.empty();
                }
                run = 0;
                i++;
            } else if (b >= 0xA1 && b <= 0xDF) {
                run = 0; // half-width katakana
                i++;
            } else if ((b >= 0x81 && b <= 0x9F) || (b >= 0xE0 && b <= 0xFC)) {
                if (i + 1 >= len) {
                    if (truncated) {
                        break; // incomplete tail of the window
                    }
                    return Optional.empty(); // input ends with a lone lead byte
                }
                int t = seg.get(ValueLayout.JAVA_BYTE, i + 1) & 0xFF;
                if (t < 0x40 || t == 0x7F || t > 0xFC) {
                    return Optional.empty();
                }
                boolean isKana = (b == 0x82 && t >= 0x9F && t <= 0xF1)  // hiragana
                    || (b == 0x83 && t <= 0x96);              // katakana (t >= 0x40 is checked above)
                if (isKana) {
                    kana++;
                    maxRun = Math.max(maxRun, ++run);
                } else {
                    run = 0;
                }
                i += 2;
            } else {
                return Optional.empty(); // 0x80, 0xA0, 0xFD..0xFF
            }
        }

        if (kana < W31J_MIN_KANA || maxRun < W31J_MIN_KANA_RUN || isValidUtf8(seg, len, truncated)) {
            return Optional.empty();
        }
        return Optional.of(new TextFormat(0, WINDOWS_31J, 1));
    }

    /// Strict UTF-8 validation (rejects overlong, surrogates and values above U+10FFFF).
    /// An incomplete sequence at the end of a truncated window is tolerated.
    private static boolean isValidUtf8(MemorySegment seg, int len, boolean truncated) {
        int i = 0;
        while (i < len) {
            int b = seg.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
            if (b < 0x80) {
                i++;
                continue;
            }
            int n;
            if (b >= 0xC2 && b <= 0xDF) {
                n = 1;
            } else if (b >= 0xE0 && b <= 0xEF) {
                n = 2;
            } else if (b >= 0xF0 && b <= 0xF4) {
                n = 3;
            } else {
                return false;
            }
            if (i + n >= len) {
                return truncated; // incomplete tail
            }
            int b1 = seg.get(ValueLayout.JAVA_BYTE, i + 1) & 0xFF;
            if (b1 < 0x80 || b1 > 0xBF
                || (b == 0xE0 && b1 < 0xA0)
                || (b == 0xED && b1 > 0x9F)
                || (b == 0xF0 && b1 < 0x90)
                || (b == 0xF4 && b1 > 0x8F)) {
                return false;
            }
            for (int k = 2; k <= n; k++) {
                int c = seg.get(ValueLayout.JAVA_BYTE, i + k) & 0xFF;
                if (c < 0x80 || c > 0xBF) {
                    return false;
                }
            }
            i += n + 1;
        }
        return true;
    }

}
