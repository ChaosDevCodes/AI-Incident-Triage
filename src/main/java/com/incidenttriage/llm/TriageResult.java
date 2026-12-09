package com.incidenttriage.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/** The JSON returned by POST /api/incidents/{id}/triage. */
public record TriageResult(String likelyRootCause, List<String> suggestedFixes,
                           Confidence confidence, List<Reference> references) {

    public static final String INSUFFICIENT_DATA = "insufficient data";

    /** A source the answer relies on: exactly one of incidentId / runbookId is set. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Reference(UUID incidentId, UUID runbookId, String snippet) {
    }

    /** Returned when retrieval found nothing useful: we refuse to guess instead of asking the LLM to invent. */
    public static TriageResult insufficientData() {
        return new TriageResult(INSUFFICIENT_DATA, List.of(), Confidence.NONE, List.of());
    }
}
