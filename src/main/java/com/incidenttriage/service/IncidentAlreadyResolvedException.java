package com.incidenttriage.service;

import java.util.UUID;

/** Mapped to HTTP 409: the incident already has a recorded resolution. */
public class IncidentAlreadyResolvedException extends RuntimeException {

    public IncidentAlreadyResolvedException(UUID id) {
        super("Incident " + id + " is already resolved");
    }
}
