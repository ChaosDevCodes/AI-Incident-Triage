package com.incidenttriage.llm;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.RunbookHit;
import com.incidenttriage.domain.SimilarIncident;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Builds the grounded triage prompt. The wording lives in {@code resources/prompts/*.txt} so it can be reviewed
 * and changed without touching Java; this class only fills in the data and keeps the prompt a bounded size.
 */
@Component
public class PromptBuilder {

    static final int MAX_LOG_CHARS = 3_000;
    static final int MAX_PAST_SYMPTOM_CHARS = 600;
    static final int MAX_PAST_RESOLUTION_CHARS = 800;
    static final int MAX_RUNBOOK_CHARS = 1_000;

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private final String systemTemplate = load("prompts/triage-system.txt");
    private final String userTemplate = load("prompts/triage-user.txt");
    private final String retryTemplate = load("prompts/triage-retry.txt");

    public BuiltPrompt build(Incident incident, RetrievalResult retrieval) {
        String user = fill(userTemplate, Map.of(
                "service", orUnknown(incident.getService()),
                "severity", incident.getSeverity() == null ? "unknown" : incident.getSeverity().name(),
                "title", incident.getTitle(),
                "logs", orNone(truncate(incident.getLogText(), MAX_LOG_CHARS)),
                "stackTrace", orNone(truncate(incident.getStackTrace(), MAX_LOG_CHARS)),
                "pastIncidents", pastIncidents(retrieval.incidents()),
                "runbooks", runbooks(retrieval.runbookHits())));
        return new BuiltPrompt(systemTemplate.strip(), user);
    }

    /** Same prompt plus an explanation of what was wrong with the previous reply, for the single retry. */
    public BuiltPrompt withCorrection(BuiltPrompt original, String problem) {
        return new BuiltPrompt(original.system(), original.user() + fill(retryTemplate, Map.of("problem", problem)));
    }

    private static String pastIncidents(List<SimilarIncident> incidents) {
        if (incidents.isEmpty()) {
            return "(none)";
        }
        return incidents.stream().map(PromptBuilder::pastIncident).collect(Collectors.joining("\n\n"));
    }

    private static String orUnknown(String value) {
        return value == null ? "unknown" : value;
    }

    private static String pastIncident(SimilarIncident similar) {
        Incident i = similar.incident();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "[INCIDENT %s] service=%s severity=%s status=%s similarity=%.2f%n",
                i.getId(), orUnknown(i.getService()), i.getSeverity() == null ? "unknown" : i.getSeverity(),
                i.getStatus(), similar.score()));
        sb.append("Title: ").append(i.getTitle()).append('\n');
        sb.append("Symptoms: ").append(truncate(i.getNormalizedText(), MAX_PAST_SYMPTOM_CHARS)).append('\n');
        if (i.getStatus() == IncidentStatus.RESOLVED) {
            sb.append("Root cause: ").append(truncate(i.getRootCause(), MAX_PAST_RESOLUTION_CHARS)).append('\n');
            sb.append("Fix: ").append(truncate(i.getResolutionFix(), MAX_PAST_RESOLUTION_CHARS));
        } else {
            sb.append("Resolution: no resolution recorded yet");
        }
        return sb.toString();
    }

    private static String runbooks(List<RunbookHit> hits) {
        if (hits.isEmpty()) {
            return "(none)";
        }
        return hits.stream()
                .map(h -> String.format(Locale.ROOT, "[RUNBOOK %s] \"%s\" similarity=%.2f%n%s",
                        h.runbookId(), h.title(), h.score(), truncate(h.text(), MAX_RUNBOOK_CHARS)))
                .collect(Collectors.joining("\n\n"));
    }

    private static String orNone(String text) {
        return text == null || text.isBlank() ? "(none)" : text;
    }

    private static String truncate(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + " ...[truncated]";
    }

    /** One pass over the template: values are inserted literally and never scanned for placeholders again. */
    private static String fill(String template, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            if (value == null) {
                throw new IllegalStateException("No value for prompt placeholder {{" + m.group(1) + "}}");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String load(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load prompt template " + path, e);
        }
    }
}
