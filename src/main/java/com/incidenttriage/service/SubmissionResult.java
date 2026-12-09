package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import java.util.List;
import com.incidenttriage.domain.SimilarIncident;

/**
 * @param indexed false if the incident was saved but could not be embedded (e.g. Ollama was down),
 *                meaning it will not show up in similarity search until POST /api/admin/reindex is called
 */
public record SubmissionResult(Incident incident, List<SimilarIncident> similar, boolean indexed) {
}
