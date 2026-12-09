package com.incidenttriage.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.incidenttriage.service.SubmissionResult;
import java.util.List;

/**
 * Response of POST /api/incidents: the incident's own fields (flattened), its closest past incidents, and whether
 * it was indexed. {@code indexed=false} means it was saved but is not searchable yet (see POST /api/admin/reindex).
 */
public record IncidentCreatedResponse(@JsonUnwrapped IncidentResponse incident,
                                      List<SimilarIncidentResponse> similarIncidents, boolean indexed) {

    public static IncidentCreatedResponse from(SubmissionResult result) {
        return new IncidentCreatedResponse(IncidentResponse.from(result.incident()),
                result.similar().stream().map(SimilarIncidentResponse::from).toList(), result.indexed());
    }
}
