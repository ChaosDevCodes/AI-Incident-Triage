package com.incidenttriage.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.incidenttriage.domain.IncidentLimits;
import com.incidenttriage.domain.Severity;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request body of PATCH /api/incidents/{id}: sets service and/or severity after the fact (typically after an import
 * of raw logs). A field that is left out stays as it was; at least one must be given.
 */
public record ClassifyIncidentRequest(
        @Size(max = IncidentLimits.SERVICE_MAX) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String service,
        Severity severity) {

    @JsonIgnore
    @AssertTrue(message = "give at least one of service and severity")
    public boolean isAtLeastOneGiven() {
        return service != null || severity != null;
    }
}
