package com.incidenttriage.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.incidenttriage.service.SubmissionResult;
import java.util.List;

/** Response of POST /api/incidents: the incident's own fields (flattened) plus its closest past incidents. */
public record IncidentCreatedResponse(@JsonUnwrapped IncidentResponse incident,
                                      List<SimilarIncidentResponse> similarIncidents) {

    public static IncidentCreatedResponse from(SubmissionResult result) {
        return new IncidentCreatedResponse(IncidentResponse.from(result.incident()),
                result.similar().stream().map(SimilarIncidentResponse::from).toList());
    }
}
