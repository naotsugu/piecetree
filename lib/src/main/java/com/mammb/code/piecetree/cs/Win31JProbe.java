package com.mammb.code.piecetree.cs;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/// Windows-31J (MS932) probe.
///
/// Heuristics:
///
/// - Characters at or beyond JIS level 2 kanji (0x989F and above) are rare in ordinary text
///   and never dominate it, so they are treated as suspicious. A single occurrence is
///   tolerated (e.g. a name written with an IBM extension character), but this probe is
///   eliminated when such characters appear {@value #MAX_RARE_RUN} times in a row, or when
///   they make up more than 10% of the non-ASCII characters (after at least
///   {@value #MIN_SAMPLE} of them have been seen). Other encodings read as Windows-31J,
///   UTF-8 in particular, hit this range frequently.
/// - Ordinary Japanese text that is not ASCII-dominated consists mainly of hiragana and
///   JIS level 1 kanji, so their share of the non-ASCII characters is reflected in
///   [#confidence()].
///
/// Layout of the double-byte area (ku = row of JIS X 0208):
///
/// | Ku        | Range             | Contents |
/// |-----------|-------------------|----------|
/// | 01 - 02   | 0x8140 - 0x81FC   | Symbols: punctuation, brackets, arrows, mathematical symbols |
/// | 03        | 0x824F - 0x829A   | Full-width digits and Latin letters (upper and lower case) |
/// | 04        | 0x829F - 0x82F1   | Hiragana |
/// | 05        | 0x8340 - 0x8396   | Full-width katakana |
/// | 06 - 07   | 0x839F - 0x8491   | Greek and Cyrillic letters |
/// | 08        | 0x849F - 0x84BE   | Box-drawing elements |
/// | 09 - 15   | 0x8540 - 0x889E   | Undefined in JIS X 0208. Windows (CP932) assigns the vendor-dependent characters of ku 13 (circled digits, Roman numerals, etc.) |
/// | 16 - 47   | 0x889F - 0x9872   | JIS level 1 kanji (ordered by reading) |
/// | 48 - 84   | 0x989F - 0xEAA4   | JIS level 2 kanji (ordered by radical and stroke count) |
/// | 85 - 94   | 0xEB40 - 0xEFFC   | Undefined in JIS X 0208. Depending on the environment: user-defined characters, NEC selected IBM extension characters, etc. |
///
/// Windows-31J also defines the user-defined area (0xF040 - 0xF9FC) and the IBM extension
/// (0xFA40 - 0xFC4B). Both lie beyond level 2 and are treated as rare characters.
public final class Win31JProbe implements CharsetProbe {

    // Valid codes, taken from the JDK decoder so that misses match actual decoding.
    // Single bytes use index 0x00..0xFF, double bytes use (lead << 8 | trail).
    private static final BitSet VALID = validCodes();

    private static final int HIRAGANA_FIRST = 0x829F;
    private static final int HIRAGANA_LAST = 0x82F1;
    private static final int LEVEL1_FIRST = 0x889F;
    private static final int LEVEL1_LAST = 0x9872;
    private static final int LEVEL2_FIRST = 0x989F;

    // Eliminate on this many consecutive rare characters
    static final int MAX_RARE_RUN = 3;
    // Eliminate when rare characters exceed this share of non-ASCII characters
    private static final double MAX_RARE_RATIO = 0.1;
    // Minimum number of non-ASCII characters before the share is evaluated
    static final int MIN_SAMPLE = 20;

    private final int missLimit;
    private List<Long> misses;
    private long lastOffset = -1;

    // Pending lead byte, or 0
    private int lead;
    private long leadOffset;

    private boolean viable = true;
    private long chars;
    private long controls;
    // Non-ASCII characters and their breakdown
    private long wide;
    private long hiragana;
    private long kanji;
    // Symbols, full-width alphanumerics and katakana
    private long common;
    private long other;
    // Level 2 kanji and beyond, and the length of the current run of them
    private long rare;
    private int rareRun;

    public Win31JProbe() {
        this(0);
    }

    public Win31JProbe(int missLimit) {
        if (missLimit < 0)
            throw new IllegalArgumentException("missLimit: " + missLimit);
        this.missLimit = missLimit;
    }

    @Override
    public boolean feed(long word, long offset, long totalSize) {
        if (offset < 0 || totalSize < 0) {
            throw new IllegalArgumentException("offset: " + offset + ", totalSize: " + totalSize);
        }
        if (!viable) return false;
        if (lastOffset >= 0 && offset != lastOffset + 8) lead = 0;
        lastOffset = offset;
        int length = Math.clamp(totalSize - offset, 0, 8);

        // Fast path: eight printable ASCII bytes
        if (length == 8 && lead == 0 && (word & 0x8080808080808080L) == 0
            && ((word - 0x2020202020202020L) & 0x8080808080808080L) == 0) {
            chars += 8;
            rareRun = 0;
            return true;
        }
        for (int i = 0; i < length; i++) {
            int b = (int) (word >>> (56 - 8 * i)) & 0xFF;
            if (!accept(b, offset + i)) return false;
        }
        if (offset + 8 >= totalSize && lead != 0) {
            // Truncated pair at the end of the stream
            lead = 0;
            return miss(leadOffset);
        }
        return true;
    }

    /// Accepts a single byte.
    private boolean accept(int b, long offset) {
        if (!viable) return false;
        if (lead != 0) {
            int code = lead << 8 | b;
            lead = 0;
            if (VALID.get(code)) {
                return classify(code) || (viable = false);
            }
            rareRun = 0;
            if (!miss(leadOffset)) return false;
            // An ASCII byte is not swallowed by a broken pair
            if (b >= 0x80) return true;
        }
        if (isLead(b)) {
            lead = b;
            leadOffset = offset;
            return true;
        }
        if (!VALID.get(b)) return miss(offset);
        rareRun = 0;
        if (b < 0x80) {
            chars++;
            if (b < 0x20 && b != '\t' && b != '\n' && b != '\r' && b != '\f' && b != 0x1B) controls++;
        } else {
            // Half-width kana
            chars++;
            wide++;
            other++;
        }
        return true;
    }

    /// Returns the product of the following (there is no BOM):
    ///
    /// - ASCII only: a fixed 0.4, slightly below UTF-8.
    /// - Otherwise {@code evidence * quality * balance}:
    ///   - evidence approaches 1.0 as non-ASCII characters accumulate
    ///   - quality is the share of hiragana and JIS level 1 kanji (weight 1.0), with symbols,
    ///     full-width alphanumerics and katakana weighing 0.7, other characters 0.2 and rare
    ///     characters (level 2 and beyond) 0. Recorded misses count in the denominator.
    ///   - balance is 0.5 without hiragana, rising to 1.0 when hiragana makes up 20% or more
    ///     of the non-ASCII characters
    /// - times the squared share of non-control characters.
    @Override
    public double confidence() {
        int missCount = misses == null ? 0 : misses.size();
        long total = chars + missCount;
        if (!viable || total == 0) return 0.0;
        double text = (double) (chars - controls) / total;
        // Slightly below UTF-8 so that pure ASCII resolves to UTF-8
        double result = 0.4;
        if (wide > 0) {
            // Hiragana and level 1 kanji should dominate; rare characters count for nothing
            double quality = (hiragana + kanji + 0.7 * common + 0.2 * other) / (wide + missCount);
            // Prose almost always contains hiragana (typically 20% or more of the characters)
            double balance = 0.5 + 0.5 * Math.min(1.0, (double) hiragana / wide / 0.2);
            double evidence = 0.4 + 0.6 * (1 - Math.pow(0.5, wide));
            result = evidence * quality * balance;
        }
        return result * text * text;
    }

    @Override
    public List<Long> missOffsets() {
        return misses == null ? List.of() : List.copyOf(misses);
    }

    /// @return {@code false} if the probe should be eliminated
    private boolean classify(int code) {
        chars++;
        wide++;
        if (code >= LEVEL2_FIRST) {
            rare++;
            rareRun++;
            return rareRun < MAX_RARE_RUN && !(wide >= MIN_SAMPLE && rare > wide * MAX_RARE_RATIO);
        }
        rareRun = 0;
        if (code >= HIRAGANA_FIRST && code <= HIRAGANA_LAST) {
            hiragana++;
        } else if (code >= LEVEL1_FIRST && code <= LEVEL1_LAST) {
            kanji++;
        } else if ((code >= 0x8140 && code <= 0x81FC)
            || (code >= 0x824F && code <= 0x829A)
            || (code >= 0x8340 && code <= 0x8396)) {
            common++;
        } else {
            other++;
        }
        return true;
    }

    private static boolean isLead(int b) {
        return (b >= 0x81 && b <= 0x9F) || (b >= 0xE0 && b <= 0xFC);
    }

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }

    private static BitSet validCodes() {
        var decoder = Charset.forName("windows-31j").newDecoder();
        var valid = new BitSet(0x10000);
        for (int code = 0; code < 0x10000; code++) {
            int high = code >>> 8;
            if (code > 0xFF && !isLead(high)) continue;
            if (code <= 0xFF && isLead(code)) continue;
            byte[] bytes = code > 0xFF
                ? new byte[] {(byte) high, (byte) code}
                : new byte[] {(byte) code};
            try {
                decoder.decode(ByteBuffer.wrap(bytes));
                valid.set(code);
            } catch (CharacterCodingException e) {
                // Undecodable
            }
        }
        return valid;
    }
}
