package com.incidenttriage.normalize;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Strips "noise" from log text so that the same underlying error produces the same text.
 * <p>
 * Why: embeddings capture the meaning of the exact characters they see. Two outages caused by the same
 * bug would look different to the embedding model if one contains "2024-05-01T09:00:01Z ... 10.1.2.3"
 * and the other "2024-05-10T17:45:59Z ... 10.9.9.9". Replacing volatile tokens with fixed placeholders
 * makes them identical, so similarity search matches on the error, not on the timestamp.
 * <p>
 * Rule order matters: a timestamp or UUID contains digits, so those rules must run before the generic
 * number rule, otherwise the number rule would shred them into {@code <NUM>-<NUM>-...}.
 */
@Component
public class LogNormalizer {

    private record Rule(Pattern pattern, String placeholder) {
        static Rule of(String regex, String placeholder) {
            return new Rule(Pattern.compile(regex), placeholder);
        }
    }

    private static final List<Rule> RULES = List.of(
            // 2024-05-01T12:30:45.123Z, 2024-05-01 12:30:45,123, 2024-05-01T12:30:45+02:00
            Rule.of("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}([.,]\\d+)?(Z|[+-]\\d{2}:?\\d{2})?", "<TS>"),
            Rule.of("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "<UUID>"),
            // IPv4 with optional :port. Hosts are noise; the error text carries the meaning.
            Rule.of("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b", "<IP>"),
            Rule.of("\\b0x[0-9a-fA-F]+\\b", "<HEX>"),
            // Digits not attached to a preceding letter/digit: masks "42", "30000ms", ":142)"
            // but keeps "http2", "x86", "HikariPool" style identifiers intact.
            Rule.of("(?<![A-Za-z0-9])\\d+", "<NUM>"),
            Rule.of("\\s+", " "));

    public String normalize(String text) {
        if (text == null) {
            return "";
        }
        String result = text;
        for (Rule rule : RULES) {
            result = rule.pattern().matcher(result).replaceAll(rule.placeholder());
        }
        return result.trim();
    }
}
