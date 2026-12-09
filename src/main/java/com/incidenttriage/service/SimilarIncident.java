package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;

/** A past incident plus how similar it is (cosine similarity, 0..1). */
public record SimilarIncident(Incident incident, double score) {
}
