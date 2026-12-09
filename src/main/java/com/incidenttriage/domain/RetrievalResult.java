package com.incidenttriage.domain;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Everything retrieved as grounding context for one triage request. */
public record RetrievalResult(List<SimilarIncident> incidents, List<RunbookHit> runbookHits) {

    /**
     * Context is only useful if it can teach us a fix: a runbook excerpt, or a past incident that was resolved.
     * Similar-but-unresolved incidents only repeat the problem, so they alone do not justify calling the LLM.
     */
    public boolean hasUsefulContext() {
        return !runbookHits.isEmpty()
                || incidents.stream().anyMatch(s -> s.incident().getStatus() == IncidentStatus.RESOLVED);
    }

    public Set<UUID> incidentIds() {
        return incidents.stream().map(s -> s.incident().getId()).collect(Collectors.toSet());
    }

    public Set<UUID> runbookIds() {
        return runbookHits.stream().map(RunbookHit::runbookId).collect(Collectors.toSet());
    }

    public int totalItems() {
        return incidents.size() + runbookHits.size();
    }
}
