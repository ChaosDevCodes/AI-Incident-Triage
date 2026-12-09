package com.incidenttriage.web;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;
import java.time.Instant;
import java.util.UUID;

public record IncidentResponse(UUID id, String service, Severity severity, String title,
                               String logText, String stackTrace, String normalizedText,
                               IncidentStatus status, Instant createdAt,
                               String rootCause, String fix, Instant resolvedAt) {

    public static IncidentResponse from(Incident i) {
        return new IncidentResponse(i.getId(), i.getService(), i.getSeverity(), i.getTitle(),
                i.getLogText(), i.getStackTrace(), i.getNormalizedText(), i.getStatus(), i.getCreatedAt(),
                i.getRootCause(), i.getResolutionFix(), i.getResolvedAt());
    }
}
