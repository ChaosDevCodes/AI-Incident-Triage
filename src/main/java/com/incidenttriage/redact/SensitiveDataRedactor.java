package com.incidenttriage.redact;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Masks secrets and personal data in log text BEFORE it is stored, embedded or sent to the LLM.
 * <p>
 * Production logs routinely contain bearer tokens, passwords in connection strings, cloud keys and email addresses.
 * Once such text is embedded or stored it is hard to remove, so it is masked at the door. Placeholders are fixed
 * strings ({@code <SECRET>}, {@code <EMAIL>}) so redaction does not hurt similarity matching.
 * <p>
 * Rule order matters: structured secrets (private keys, JWTs, URL credentials) run before the generic
 * {@code key=value} rule so the more specific placeholder wins.
 */
@Component
public class SensitiveDataRedactor {

    private record Rule(Pattern pattern, String replacement) {
        static Rule of(String regex, String replacement) {
            return new Rule(Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL), replacement);
        }
    }

    private static final List<Rule> RULES = List.of(
            // -----BEGIN ... PRIVATE KEY----- ... -----END ... PRIVATE KEY-----
            Rule.of("-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----", "<PRIVATE_KEY>"),
            // JSON Web Token: three base64url segments, the first two start with "eyJ"
            Rule.of("\\beyJ[A-Za-z0-9_-]{5,}\\.eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*", "<JWT>"),
            // scheme://user:password@host  keeps the scheme and host, drops the credentials
            Rule.of("([a-z][a-z0-9+.-]*://)[^\\s/:@]+:[^\\s/@]+@", "$1<CREDENTIALS>@"),
            // Authorization: Bearer xxx / Basic xxx
            Rule.of("\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}", "$1 <SECRET>"),
            // AWS access key ids, GitHub tokens, Slack tokens, generic sk- API keys
            Rule.of("\\b(AKIA|ASIA)[0-9A-Z]{16}\\b", "<SECRET>"),
            Rule.of("\\bgh[pousr]_[A-Za-z0-9]{20,}\\b", "<SECRET>"),
            Rule.of("\\bxox[abprs]-[A-Za-z0-9-]{10,}", "<SECRET>"),
            Rule.of("\\bsk-[A-Za-z0-9_-]{16,}", "<SECRET>"),
            // password=..., "api_key": "...", token: ..., secret=... (value up to whitespace, quote, comma or ;)
            Rule.of("(\\b[\\w.-]*(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key)[\\w.-]*"
                    + "[\"']?\\s*[:=]\\s*[\"']?)[^\\s\"',;&]+", "$1<SECRET>"),
            Rule.of("\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b", "<EMAIL>"),
            // 13-19 digit card numbers, optionally separated by spaces or dashes
            Rule.of("\\b(?:\\d[ -]?){13,19}\\b", "<CARD>"));

    private final boolean enabled;

    public SensitiveDataRedactor(@Value("${triage.redaction.enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    public String redact(String text) {
        if (!enabled || text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        for (Rule rule : RULES) {
            Matcher m = rule.pattern().matcher(result);
            result = m.replaceAll(rule.replacement());
        }
        return result;
    }
}
