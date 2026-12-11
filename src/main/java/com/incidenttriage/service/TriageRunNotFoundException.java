package com.incidenttriage.service;

import java.util.UUID;

public class TriageRunNotFoundException extends RuntimeException {

    public TriageRunNotFoundException(UUID incidentId) {
        super("Incident " + incidentId + " has not been triaged yet, so there is no answer to rate");
    }
}
