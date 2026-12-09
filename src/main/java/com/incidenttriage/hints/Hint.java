package com.incidenttriage.hints;

/** A suggested value plus the evidence it was based on, so the user can judge it before confirming. */
public record Hint(String value, String basis) {
}
