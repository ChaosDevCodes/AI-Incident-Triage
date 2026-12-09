package com.incidenttriage.hints;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Reads a service name and a severity out of raw log text, but only from EXPLICIT signals:
 * {@code service=orders-api}, {@code "severity":"HIGH"}, or a log level such as {@code ERROR}.
 * The result is only a suggestion that the user confirms, and every hint carries its evidence.
 *
 * <p>Rules are deliberately conservative: two different service names in one log give no suggestion, and plain
 * words such as "error" or "service" in a sentence are ignored. A missing suggestion is cheap (the user types it);
 * a wrong one looks like fact.
 */
@Component
public class LogHintExtractor {

    private static final String SEP = "\"?\\s*[:=]\\s*\"?";
    private static final String START = "(?<![A-Za-z0-9_])\"?";

    /** service=x, service.name: x, "service":"x", app=x, application_name="x" */
    private static final Pattern SERVICE = Pattern.compile(
            START + "(?:service(?:[._-]?name)?|app(?:lication)?(?:[._-]?name)?)" + SEP + "([A-Za-z0-9][A-Za-z0-9._-]{0,99})(?![A-Za-z0-9._-])",
            Pattern.CASE_INSENSITIVE);

    /** Words that follow "service:" in ordinary sentences and are not names. */
    private static final Set<String> NOT_A_SERVICE = Set.of(
            "down", "unavailable", "error", "failed", "failure", "timeout", "null", "none", "unknown", "true", "false", "ok", "up");

    /** severity=high, "severity": "Critical", sev=low */
    private static final Pattern SEVERITY = Pattern.compile(
            START + "(?:severity|sev)" + SEP + "(low|medium|high|critical)(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);

    /** level=error, "level":"warn", loglevel: fatal */
    private static final Pattern LEVEL_KEY = Pattern.compile(
            START + "(?:level|log[._-]?level|lvl)" + SEP + "(fatal|critical|severe|error|warn|warning)(?![A-Za-z0-9_])",
            Pattern.CASE_INSENSITIVE);

    /** A bare level token. Upper case only, so the word "error" in a sentence does not count. */
    private static final Pattern LEVEL_WORD = Pattern.compile("\\b(FATAL|CRITICAL|SEVERE|ERROR|WARNING|WARN)\\b");

    private static final Map<String, Integer> RANK = Map.of(
            "WARN", 1, "WARNING", 1, "ERROR", 2, "SEVERE", 2, "FATAL", 3, "CRITICAL", 3);
    private static final String[] SEVERITY_BY_RANK = {null, "MEDIUM", "HIGH", "CRITICAL"};

    public LogHints extract(String logText) {
        if (logText == null || logText.isBlank()) {
            return new LogHints(null, null);
        }
        return new LogHints(service(logText), severity(logText));
    }

    private Hint service(String log) {
        Map<String, Hint> distinct = new LinkedHashMap<>(); // lower-cased value -> first hint seen for it
        Matcher m = SERVICE.matcher(log);
        while (m.find()) {
            String value = m.group(1);
            if (NOT_A_SERVICE.contains(value.toLowerCase(Locale.ROOT))) continue;
            distinct.putIfAbsent(value.toLowerCase(Locale.ROOT), new Hint(value, m.group().replace("\"", "").strip()));
        }
        // none found, or conflicting names: do not guess
        return distinct.size() == 1 ? distinct.values().iterator().next() : null;
    }

    private Hint severity(String log) {
        Matcher explicit = SEVERITY.matcher(log);
        if (explicit.find()) {
            return new Hint(explicit.group(1).toUpperCase(Locale.ROOT), explicit.group().replace("\"", "").strip());
        }
        int highest = 0;
        String level = null;
        Matcher keyed = LEVEL_KEY.matcher(log);
        while (keyed.find()) {
            String found = keyed.group(1).toUpperCase(Locale.ROOT);
            if (RANK.get(found) > highest) { highest = RANK.get(found); level = found; }
        }
        Matcher bare = LEVEL_WORD.matcher(log);
        while (bare.find()) {
            String found = bare.group(1);
            if (RANK.get(found) > highest) { highest = RANK.get(found); level = found; }
        }
        return level == null ? null : new Hint(SEVERITY_BY_RANK[highest], "highest log level in the logs: " + level);
    }
}
