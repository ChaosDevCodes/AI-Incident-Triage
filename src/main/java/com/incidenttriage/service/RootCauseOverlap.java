package com.incidenttriage.service;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How much a suggested root cause shares with the real one: F1 over their word sets (0 = nothing shared, 1 = same).
 * Deterministic and free, so it can run on every resolution. It measures wording overlap, not meaning, so treat it
 * as a trend indicator next to the engineers' own verdicts, not as ground truth.
 */
final class RootCauseOverlap {

    private static final Pattern WORD = Pattern.compile("[a-z0-9_]{3,}");
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "was", "were", "are", "from", "has", "had", "not", "due",
            "caused", "cause", "because", "when", "which", "into", "than", "then", "its", "but", "all", "can");

    private RootCauseOverlap() {
    }

    static double score(String suggested, String actual) {
        Set<String> a = words(suggested);
        Set<String> b = words(actual);
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        Set<String> shared = new HashSet<>(a);
        shared.retainAll(b);
        if (shared.isEmpty()) {
            return 0.0;
        }
        double precision = (double) shared.size() / a.size();
        double recall = (double) shared.size() / b.size();
        return 2 * precision * recall / (precision + recall);
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        if (text != null) {
            Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
            while (m.find()) {
                if (!STOP_WORDS.contains(m.group())) {
                    words.add(m.group());
                }
            }
        }
        return words;
    }
}
