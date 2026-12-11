package com.incidenttriage.vector;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns free log text into a PostgreSQL {@code to_tsquery} string such as {@code 'hikaripool | timed | orderservice'}.
 * <p>
 * Tokens are OR-ed because a whole log never matches AND-ed; ranking ({@code ts_rank_cd}) then favours rows that share
 * more of the rare tokens. Only plain word characters survive, which also makes the string safe to hand to
 * {@code to_tsquery} (no operators can be injected). Placeholders from normalization ({@code <NUM>}) and very short or
 * very common words carry no signal and are dropped.
 */
final class KeywordQuery {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{2,}");
    private static final int MAX_TOKENS = 30;
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "from", "that", "this", "was", "are", "not", "has", "had", "but", "num", "ts",
            "ip", "uuid", "hex", "error", "warn", "info", "debug", "exception", "caused", "java", "lang", "at");

    private KeywordQuery() {
    }

    /** Returns the tsquery text, or an empty string when the input has no usable tokens. */
    static String from(String text) {
        if (text == null) {
            return "";
        }
        Set<String> tokens = new LinkedHashSet<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find() && tokens.size() < MAX_TOKENS) {
            String token = m.group().toLowerCase(Locale.ROOT);
            if (!STOP_WORDS.contains(token)) {
                tokens.add(token);
            }
        }
        return String.join(" | ", tokens);
    }
}
