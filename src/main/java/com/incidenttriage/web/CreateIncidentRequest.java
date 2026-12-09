package com.incidenttriage.web;

import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.SubmitIncidentCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body of POST /api/incidents. Size limits protect the DB and the embedding model from huge inputs. */
public record CreateIncidentRequest(
        @NotBlank @Size(max = IncidentLimits.SERVICE_MAX) String service,
        @NotNull Severity severity,
        @NotBlank @Size(max = IncidentLimits.TITLE_MAX) String title,
        @Size(max = IncidentLimits.LOG_TEXT_MAX) String logText,
        @Size(max = IncidentLimits.STACK_TRACE_MAX) String stackTrace) {

    public SubmitIncidentCommand toCommand() {
        return new SubmitIncidentCommand(service, severity, title, logText, stackTrace);
    }
}
