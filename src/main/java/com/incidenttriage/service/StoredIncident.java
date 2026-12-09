package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;

/** An incident that was saved, and whether it also made it into the vector index (false if embedding failed). */
public record StoredIncident(Incident incident, boolean indexed) {
}
