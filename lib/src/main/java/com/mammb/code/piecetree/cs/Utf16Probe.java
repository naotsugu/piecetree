package com.mammb.code.piecetree.cs;
import java.util.ArrayList;
import java.util.List;

/// UTF-16 probe. Create one instance per byte order.
public final class Utf16Probe implements CharsetProbe {

    private final boolean bigEndian;
    private final int missLimit;
    private List<Long> misses;

    private long lastOffset = -1;
    // First byte of a code unit that straddles two words, or -1
    private int carry = -1;
    // Pending high surrogate, or 0
    private int high;
    private long highOffset;

    private boolean viable = true;
    private boolean bom;
    private long chars;
    // Characters in U+0000..U+00FF that look like text (space, newline, ASCII, ...)
    private long anchors;
    private double score;

    public Utf16Probe(boolean bigEndian) {
        this(bigEndian, 0);
    }

    public Utf16Probe(boolean bigEndian, int missLimit) {
        if (missLimit < 0)
            throw new IllegalArgumentException("missLimit: " + missLimit);
        this.bigEndian = bigEndian;
        this.missLimit = missLimit;
    }

    @Override
    public boolean feed(long word, long offset, long totalSize) {
        if (offset < 0 || totalSize < 0) {
            throw new IllegalArgumentException("offset: " + offset + ", totalSize: " + totalSize);
        }
        if (!viable) return false;

        // Continuity is checked only when both offsets are known
        if (offset >= 0 && lastOffset >= 0 && offset != lastOffset + 8) {
            carry = -1;
            high = 0;
        }
        lastOffset = offset;
        int length = Math.clamp(totalSize - offset, 0, 8);

        if (offset == 0 && length >= 2) {
            int first = order((int) (word >>> 48));
            if (first == 0xFEFF) bom = true;
            // A reversed BOM means the other byte order
            if (first == 0xFFFE) return viable = false;
        }

        // Skip one byte if a new run starts in the middle of a code unit
        int i = (carry < 0 && offset >= 0) ? (int) (offset & 1) : 0;

        if (carry >= 0 && length > 0) {
            int raw = (carry << 8) | (int) (word >>> 56);
            carry = -1;
            if (!accept(raw, offset < 0 ? -1 : offset - 1)) return false;
            i = 1;
        }
        for (; i + 1 < length; i += 2) {
            int raw = (int) (word >>> (48 - 8 * i)) & 0xFFFF;
            if (!accept(raw, offset < 0 ? -1 : offset + i)) return false;
        }
        if (i == length - 1) carry = (int) (word >>> (56 - 8 * i)) & 0xFF;

        if (offset + 8 >= totalSize) {
            // A high surrogate or a single byte left at the end of the stream
            if (high != 0) {
                high = 0;
                if (!miss(highOffset)) return false;
            }
            if (carry >= 0) {
                carry = -1;
                return miss(offset < 0 ? -1 : offset + length - 1);
            }
        }
        return true;
    }

    /// Accepts one code unit as read in big-endian order.
    private boolean accept(int raw, long offset) {
        if (!viable) return false;
        char c = (char) order(raw);

        if (high != 0) {
            if (Character.isLowSurrogate(c)) {
                add(Character.toCodePoint((char) high, c));
                high = 0;
                return true;
            }
            // The high surrogate has no partner
            high = 0;
            if (!miss(highOffset)) return false;
        }
        if (Character.isHighSurrogate(c)) {
            high = c;
            highOffset = offset;
            return true;
        }
        if (Character.isLowSurrogate(c)) return miss(offset);
        add(c);
        return true;
    }

    /// Returns 1.0 for a BOM without misses. Otherwise, the score is the average
    /// character weight, scaled by the amount of evidence ({@code n / (n + 4)}):
    ///
    /// - ASCII, kana and full-width forms weigh 1.0, kanji 0.6, other defined characters 0.3.
    ///   Controls, private use, unassigned code points and byte-swapped TAB, LF, CR and
    ///   space weigh 0.
    /// - Recorded misses count as characters with weight 0.
    /// - Without any character in U+0000..U+00FF the score is multiplied by 0.3, because
    ///   8-bit text read as UTF-16 never produces them.
    @Override
    public double confidence() {
        int missCount = misses == null ? 0 : misses.size();
        long total = chars + missCount;
        if (!viable || total == 0) return 0.0;
        if (bom && missCount == 0) return 1.0;
        double result = score / total;
        // 8-bit text read as UTF-16 never produces U+00xx, so their absence is suspicious
        if (anchors == 0) result *= 0.3;
        return result * total / (total + 4.0);
    }

    @Override
    public List<Long> missOffsets() {
        return misses == null ? List.of() : List.copyOf(misses);
    }

    private void add(int cp) {
        chars++;
        double weight = weight(cp);
        score += weight;
        if (cp <= 0xFF && weight > 0) anchors++;
    }

    private static double weight(int cp) {
        if (cp == '\n' || cp == '\r' || cp == '\t' || (cp >= 0x20 && cp < 0x7F)) return 1.0;
        // Kana, CJK punctuation, full-width and half-width forms
        if ((cp >= 0x3000 && cp <= 0x30FF) || (cp >= 0xFF00 && cp <= 0xFFEF)) return 1.0;
        // Byte-swapped TAB, LF, CR, space
        if (cp == 0x0900 || cp == 0x0A00 || cp == 0x0D00 || cp == 0x2000) return 0.0;
        // Kanji alone is weak evidence: pairs of ASCII bytes also land here
        if (cp >= 0x4E00 && cp <= 0x9FFF) return 0.6;
        return switch (Character.getType(cp)) {
            case Character.CONTROL, Character.PRIVATE_USE, Character.UNASSIGNED -> 0.0;
            default -> 0.3;
        };
    }

    private boolean miss(long offset) {
        if (missLimit == 0) return viable = false;
        if (misses == null) misses = new ArrayList<>();
        misses.add(offset);
        return viable = misses.size() < missLimit;
    }

    private int order(int raw) {
        return bigEndian ? raw : Character.reverseBytes((char) raw);
    }
}
