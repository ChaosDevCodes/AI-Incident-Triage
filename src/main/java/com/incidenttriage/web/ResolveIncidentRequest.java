package com.incidenttriage.web;

import com.incidenttriage.domain.IncidentLimits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body of POST /api/incidents/{id}/resolution: what actually went wrong and what fixed it. */
public record ResolveIncidentRequest(
        @NotBlank @Size(max = IncidentLimits.ROOT_CAUSE_MAX) String rootCause,
        @NotBlank @Size(max = IncidentLimits.FIX_MAX) String fix) {
}
