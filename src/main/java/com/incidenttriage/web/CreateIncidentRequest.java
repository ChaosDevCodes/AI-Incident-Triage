package com.incidenttriage.web;

import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.SubmitIncidentCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body of POST /api/incidents. Size limits protect the DB and the embedding model from huge inputs. */
public record CreateIncidentRequest(
        @NotBlank @Size(max = 100) String service,
        @NotNull Severity severity,
        @NotBlank @Size(max = 300) String title,
        @Size(max = 50_000) String logText,
        @Size(max = 50_000) String stackTrace) {

    public SubmitIncidentCommand toCommand() {
        return new SubmitIncidentCommand(service, severity, title, logText, stackTrace);
    }
}
