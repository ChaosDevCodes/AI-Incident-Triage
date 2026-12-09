package com.incidenttriage.service;

import com.incidenttriage.domain.Severity;

/** Input to the service layer, so the service does not depend on web-layer DTOs. */
public record SubmitIncidentCommand(String service, Severity severity, String title,
                                    String logText, String stackTrace) {
}
