package com.incidenttriage.service;

import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.domain.Incident;
import java.util.List;

public record SubmissionResult(Incident incident, List<SimilarIncident> similar) {
}
