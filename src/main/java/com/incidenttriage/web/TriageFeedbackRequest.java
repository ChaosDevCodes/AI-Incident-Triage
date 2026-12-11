package com.incidenttriage.web;

import com.incidenttriage.domain.TriageVerdict;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body of POST /api/incidents/{id}/triage/feedback. */
public record TriageFeedbackRequest(@NotNull TriageVerdict verdict, @Size(max = 1000) String comment) {
}
