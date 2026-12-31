package com.mammb.code.piecetree.cs;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public class CharsetEstimator {

    private final List<CharsetProbe> candidates;
    private final Charset fallbackCharset;
    private final List<CharsetProbe> temp = new ArrayList<>();

    public CharsetEstimator(List<CharsetProbe> candidates, Charset fallbackCharset) {
        this.candidates = candidates.stream().filter(p -> p.charset() != null).collect(Collectors.toList());
        this.fallbackCharset = fallbackCharset;
    }

    public static CharsetEstimator of() {
        return new CharsetEstimator(CharsetProbe.defaultProbes(), StandardCharsets.UTF_8);
    }

    public boolean feed(long word, long offset, long totalSize) {
        for (CharsetProbe candidate : candidates) {
            boolean viable = candidate.feed(word, offset, totalSize);
            if (!viable) temp.add(candidate);
        }
        candidates.removeAll(temp);
        temp.clear();
        return candidates.size() <= 1;
    }

    public Charset charset() {
        return candidates.stream().sorted(
            Comparator.comparing(CharsetProbe::confidence, Comparator.reverseOrder())
                      .thenComparing(p -> p.missOffsets().size()))
            .map(CharsetProbe::charset).findFirst().orElse(fallbackCharset);
    }

}
