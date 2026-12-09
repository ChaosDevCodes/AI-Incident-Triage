package com.incidenttriage.service;

import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;

/** Optional filters for listing incidents. A null field means "don't filter on this". */
public record IncidentFilter(String service, Severity severity, IncidentStatus status) {
}
