package com.incidenttriage.service;

/** The uploaded runbook cannot be accepted (wrong type, empty, bad name). Mapped to HTTP 400. */
public class InvalidRunbookException extends RuntimeException {

    public InvalidRunbookException(String message) {
        super(message);
    }
}
