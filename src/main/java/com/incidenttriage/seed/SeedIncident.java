package com.incidenttriage.seed;

import com.incidenttriage.domain.Severity;

/** One synthetic demo incident. {@code rootCause} and {@code fix} are null for incidents left unresolved on purpose. */
public record SeedIncident(String service, Severity severity, String title, String logText, String stackTrace,
                           String rootCause, String fix) {

    public boolean resolved() {
        return rootCause != null && !rootCause.isBlank();
    }
}
