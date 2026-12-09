package com.incidenttriage.web;

import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.SimilarIncident;
import java.util.UUID;

/** A similar past incident with its cosine similarity score (rounded to 4 decimals). */
public record SimilarIncidentResponse(UUID incidentId, String service, Severity severity, String title,
                                      IncidentStatus status, double score) {

    public static SimilarIncidentResponse from(SimilarIncident s) {
        var i = s.incident();
        return new SimilarIncidentResponse(i.getId(), i.getService(), i.getSeverity(), i.getTitle(),
                i.getStatus(), Math.round(s.score() * 10_000) / 10_000.0);
    }
}
