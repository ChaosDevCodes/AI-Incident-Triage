package com.incidenttriage.service;

import com.incidenttriage.domain.Severity;

/**
 * Input to the service layer, so the service does not depend on web-layer DTOs.
 *
 * @param sourceRef optional idempotency key (e.g. an alert fingerprint): a second submission with the same key is
 *                  rejected by the database, see {@code IncidentService#existsBySourceRef}
 */
public record SubmitIncidentCommand(String service, Severity severity, String title,
                                    String logText, String stackTrace, String sourceRef) {

    public SubmitIncidentCommand(String service, Severity severity, String title, String logText, String stackTrace) {
        this(service, severity, title, logText, stackTrace, null);
    }
}
