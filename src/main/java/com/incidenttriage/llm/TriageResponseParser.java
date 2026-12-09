package com.incidenttriage.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Turns the raw LLM text into a validated {@link TriageResult}.
 * <p>
 * LLM output is untrusted input, exactly like a request body from the internet: it may be wrapped in prose or
 * markdown fences, truncated, have missing fields, or invent values. We parse leniently around the JSON
 * (strip the wrapper) but validate strictly inside it. Error messages are written for the model: on a retry
 * they are sent back so it can fix its own mistake.
 */
@Component
public class TriageResponseParser {

    static final int MAX_FIXES = 10;
    static final int MAX_SNIPPET = 500;

    private final ObjectMapper objectMapper;

    public TriageResponseParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public TriageResult parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("the response was empty; expected a JSON object");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw invalid("no JSON object found in the response");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw.substring(start, end + 1));
        } catch (JsonProcessingException e) {
            throw invalid("the response is not valid JSON: " + e.getOriginalMessage());
        }

        String rootCause = requiredText(root, "likelyRootCause");
        List<String> fixes = fixes(root.get("suggestedFixes"));
        Confidence confidence = confidence(root.get("confidence"));
        List<TriageResult.Reference> references = references(root.get("references"));
        return new TriageResult(rootCause, fixes, confidence, references);
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw invalid(field + " must be a non-empty string");
        }
        return value.asText().trim();
    }

    private static List<String> fixes(JsonNode node) {
        String message = "suggestedFixes must be an array of 1 to " + MAX_FIXES + " non-empty strings";
        if (node == null || !node.isArray() || node.isEmpty() || node.size() > MAX_FIXES) {
            throw invalid(message);
        }
        List<String> fixes = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank()) {
                throw invalid(message);
            }
            fixes.add(item.asText().trim());
        }
        return fixes;
    }

    private static Confidence confidence(JsonNode node) {
        String message = "confidence must be one of LOW, MEDIUM, HIGH";
        if (node == null || !node.isTextual()) {
            throw invalid(message);
        }
        try {
            Confidence c = Confidence.valueOf(node.asText().trim().toUpperCase(Locale.ROOT));
            if (c == Confidence.NONE) {
                throw invalid(message);
            }
            return c;
        } catch (IllegalArgumentException e) {
            throw invalid(message);
        }
    }

    private static List<TriageResult.Reference> references(JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw invalid("references must be a non-empty array citing the context you used");
        }
        List<TriageResult.Reference> references = new ArrayList<>();
        for (int i = 0; i < node.size(); i++) {
            JsonNode ref = node.get(i);
            String where = "references[" + i + "]";
            if (!ref.isObject()) {
                throw invalid(where + " must be an object");
            }
            boolean hasIncident = ref.hasNonNull("incidentId");
            boolean hasRunbook = ref.hasNonNull("runbookId");
            if (hasIncident == hasRunbook) {
                throw invalid(where + " must contain exactly one of incidentId or runbookId");
            }
            UUID incidentId = hasIncident ? uuid(ref.get("incidentId"), where + ".incidentId") : null;
            UUID runbookId = hasRunbook ? uuid(ref.get("runbookId"), where + ".runbookId") : null;
            String snippet = requiredText(ref, "snippet");
            if (snippet.length() > MAX_SNIPPET) {
                snippet = snippet.substring(0, MAX_SNIPPET); // keep responses small; the id is what matters
            }
            references.add(new TriageResult.Reference(incidentId, runbookId, snippet));
        }
        return references;
    }

    private static UUID uuid(JsonNode node, String where) {
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException e) {
            throw invalid(where + " is not a valid UUID");
        }
    }

    private static InvalidLlmOutputException invalid(String message) {
        return new InvalidLlmOutputException(message);
    }
}
