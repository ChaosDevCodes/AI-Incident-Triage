package com.incidenttriage.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body of POST /api/incidents/{id}/resolution: what actually went wrong and what fixed it. */
public record ResolveIncidentRequest(
        @NotBlank @Size(max = 5_000) String rootCause,
        @NotBlank @Size(max = 5_000) String fix) {
}
